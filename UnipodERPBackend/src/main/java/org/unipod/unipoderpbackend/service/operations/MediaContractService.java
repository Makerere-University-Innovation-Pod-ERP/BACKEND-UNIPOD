package org.unipod.unipoderpbackend.service.operations;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.unipod.unipoderpbackend.dto.finance.CreateInvoiceRequest;
import org.unipod.unipoderpbackend.dto.operations.MediaContractDocumentResponse;
import org.unipod.unipoderpbackend.dto.operations.MediaContractRequest;
import org.unipod.unipoderpbackend.dto.operations.MediaContractStatusRequest;
import org.unipod.unipoderpbackend.dto.operations.UpdateMediaContractRequest;
import org.unipod.unipoderpbackend.exception.operations.InvalidOperationsRequestException;
import org.unipod.unipoderpbackend.exception.operations.OperationsConflictException;
import org.unipod.unipoderpbackend.exception.operations.OperationsNotFoundException;
import org.unipod.unipoderpbackend.exception.operations.SignedContractDocumentRequiredException;
import org.unipod.unipoderpbackend.exception.storage.DocumentStorageException;
import org.unipod.unipoderpbackend.model.finance.InvoiceSourceType;
import org.unipod.unipoderpbackend.model.operations.MediaContract;
import org.unipod.unipoderpbackend.model.operations.MediaContractDocument;
import org.unipod.unipoderpbackend.model.operations.MediaContractStatus;
import org.unipod.unipoderpbackend.repository.operations.MediaContractDocumentRepository;
import org.unipod.unipoderpbackend.repository.operations.MediaContractRepository;
import org.unipod.unipoderpbackend.service.audit.AuditTrail;
import org.unipod.unipoderpbackend.service.notification.StandardNotifications;
import org.unipod.unipoderpbackend.service.finance.InvoiceService;
import org.unipod.unipoderpbackend.service.storage.DocumentStorage;

@Service
public class MediaContractService {
    private static final Logger log = LoggerFactory.getLogger(MediaContractService.class);
    private static final String DEFAULT_CONTENT_TYPE = "application/octet-stream";
    private static final Set<String> ALLOWED_CONTENT_TYPES = Set.of(
            "application/pdf",
            "application/msword",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "image/jpeg",
            "image/png"
    );
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("pdf", "doc", "docx", "jpg", "jpeg", "png");

    private final MediaContractRepository contracts;
    private final MediaContractDocumentRepository contractDocuments;
    private final InvoiceService invoices;
    private final AuditTrail auditTrail;
    private final StandardNotifications notifications;
    private final DocumentStorage storage;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final long maxFileSize;
    public MediaContractService(MediaContractRepository contracts, MediaContractDocumentRepository contractDocuments,
                                InvoiceService invoices, AuditTrail auditTrail, StandardNotifications notifications,
                                DocumentStorage storage,
                                ObjectMapper mapper, Clock clock,
                                @Value("${storage.s3.max-file-size}") long maxFileSize) {
        if (maxFileSize <= 0) {
            throw new IllegalStateException("The storage file size limit must be greater than zero.");
        }
        this.contracts = contracts; this.contractDocuments = contractDocuments; this.invoices = invoices;
        this.auditTrail = auditTrail; this.notifications = notifications; this.storage = storage; this.mapper = mapper; this.clock = clock;
        this.maxFileSize = maxFileSize;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list() {
        return contracts.findAllByOrderByEventDateDescCreatedAtDesc().stream()
                .map(contract -> toResponse(contract, false)).toList();
    }

    @Transactional(readOnly = true)
    public Map<String, Object> get(UUID id) {
        return toResponse(require(id), true);
    }

    @Transactional
    public Map<String, Object> create(MediaContractRequest request, String actor) {
        if (request.signed_contract_doc_id() != null) {
            throw new InvalidOperationsRequestException(
                    "A signed contract document can only be attached by signing a draft contract.");
        }
        Instant now = clock.instant();
        long seq = contracts.nextCodeSeq();
        int year = LocalDate.ofInstant(now, java.time.ZoneId.of("Africa/Kampala")).getYear();
        String code = "MCTR-" + year + "-" + String.format("%04d", seq);
        String milestones = request.milestone_payment_dates() == null ? "[]" : writeJson(request.milestone_payment_dates());
        String staff = request.assigned_staff() == null ? "[]" : writeJson(request.assigned_staff());
        MediaContract c = new MediaContract(UUID.randomUUID(), code, request.client().trim(), request.event_name().trim(),
                request.event_date(), clean(request.venue()), request.agreed_price(),
                request.currency(), milestones,
                null, staff, actor, now);
        c.setClientEmail(request.customer_email(), now);
        contracts.saveAndFlush(c);
        if (Boolean.TRUE.equals(request.generate_invoices())) {
            if (!"UGX".equalsIgnoreCase(c.getCurrency())) {
                throw new InvalidOperationsRequestException("Invoices can only be generated for UGX media contracts.");
            }
            if (request.customer_email() == null || request.customer_email().isBlank()) {
                throw new InvalidOperationsRequestException("customer_email is required when generating invoices.");
            }
            generateMilestoneInvoices(c, request, actor);
            contracts.saveAndFlush(c);
        }
        auditTrail.record(actor, "media_contract.created", "media_contract", c.getId(), null,
                AuditTrail.details("code", code, "client", c.getClient()));
        return toResponse(c, true);
    }

    @Transactional
    public Map<String, Object> update(UUID id, UpdateMediaContractRequest request, String actor) {
        MediaContract contract = require(id);
        if (request.signed_contract_doc_id() != null) {
            MediaContractDocument document = contractDocuments.findById(request.signed_contract_doc_id())
                    .orElseThrow(() -> new OperationsNotFoundException("Signed contract document not found."));
            if (!document.getContractId().equals(contract.getId())) {
                throw new InvalidOperationsRequestException(
                        "The signed contract document does not belong to this contract.");
            }
        }
        String previousClient = contract.getClient();
        String previousEvent = contract.getEventName();
        String milestones = request.milestone_payment_dates() == null
                ? contract.getMilestonePaymentDates() : writeJson(request.milestone_payment_dates());
        String staff = request.assigned_staff() == null
                ? contract.getAssignedStaff() : writeJson(request.assigned_staff());
        UUID documentId = request.signed_contract_doc_id() == null
                ? contract.getSignedContractDocId() : request.signed_contract_doc_id();
        contract.updateDetails(request.client(), request.event_name(), request.event_date(), request.venue(),
                request.agreed_price(), request.currency(), milestones, documentId, staff, clock.instant());
        if (request.customer_email() != null) {
            contract.setClientEmail(request.customer_email(), clock.instant());
        }
        contracts.saveAndFlush(contract);
        auditTrail.record(actor, "media_contract.updated", "media_contract", contract.getId(),
                AuditTrail.details("client", previousClient, "eventName", previousEvent),
                AuditTrail.details("client", contract.getClient(), "eventName", contract.getEventName()));
        return toResponse(contract, true);
    }

    @Transactional
    public void delete(UUID id, String actor) {
        MediaContract contract = require(id);
        contract.assertEditable();
        String code = contract.getCode();
        String client = contract.getClient();
        contracts.delete(contract);
        contracts.flush();
        auditTrail.record(actor, "media_contract.deleted", "media_contract", id,
                AuditTrail.details("code", code, "client", client), null);
    }

    @Transactional
    public Map<String, Object> transition(UUID id, MediaContractStatusRequest request, String actor) {
        MediaContract contract = contracts.findByIdForUpdate(id)
                .orElseThrow(() -> new OperationsNotFoundException("Media contract not found."));
        UUID requestedDocumentId = request.signedContractDocId();
        if (request.status() == MediaContractStatus.SIGNED) {
            UUID documentId = requestedDocumentId == null ? contract.getSignedContractDocId() : requestedDocumentId;
            if (documentId == null) {
                throw new SignedContractDocumentRequiredException();
            }
            MediaContractDocument document = contractDocuments.findByIdForUpdate(documentId)
                    .orElseThrow(() -> new OperationsNotFoundException("Signed contract document not found."));
            if (!document.getContractId().equals(contract.getId())) {
                throw new InvalidOperationsRequestException(
                        "The signed contract document does not belong to this contract.");
            }
        }
        String previous = contract.getStatus();
        Instant now = clock.instant();
        contract.transitionTo(request.status(), requestedDocumentId, actor, now);
        contracts.saveAndFlush(contract);
        auditTrail.record(actor, "media_contract.status_changed", "media_contract", contract.getId(),
                AuditTrail.details("status", previous),
                AuditTrail.details("status", contract.getStatus()));
        notifyStatus(contract);
        return toResponse(contract, true);
    }

    @Transactional
    public MediaContractDocumentResponse uploadSignedContract(UUID id, String name, MultipartFile file, String actor) {
        String contentType = requireAllowedContentType(file);
        String reference;
        try {
            reference = storage.upload(file);
        } catch (IOException exception) {
            throw new DocumentStorageException(exception);
        }
        try {
            MediaContract contract = contracts.findByIdForUpdate(id)
                    .orElseThrow(() -> new OperationsNotFoundException("Media contract not found."));
            if (!"DRAFT".equals(contract.getStatus())) {
                throw new OperationsConflictException(
                        "CONTRACT_NOT_DRAFT", "Only a draft media contract can be signed.");
            }
            Instant now = clock.instant();
            String documentName = cleanName(name, contract);
            MediaContractDocument document = new MediaContractDocument(
                    UUID.randomUUID(), contract.getId(), documentName,
                    safeFilename(file.getOriginalFilename(), documentName), contentType, file.getSize(),
                    reference, actor, now);
            contractDocuments.saveAndFlush(document);
            contract.transitionTo(MediaContractStatus.SIGNED, document.getId(), actor, now);
            contracts.saveAndFlush(contract);
            auditTrail.record(actor, "media_contract.signed", "media_contract", contract.getId(),
                    AuditTrail.details("status", "DRAFT"),
                    AuditTrail.details("status", contract.getStatus(), "documentId", document.getId()));
            notifyStatus(contract);
            return toDocumentResponse(contract.getId(), document);
        } catch (RuntimeException exception) {
            deleteAfterFailure(reference, exception);
            throw exception;
        }
    }

    @Transactional(readOnly = true)
    public DownloadedContractDocument downloadSignedContract(UUID id) {
        MediaContract contract = require(id);
        UUID documentId = contract.getSignedContractDocId();
        if (documentId == null) {
            throw new OperationsNotFoundException("No signed contract document is attached.");
        }
        MediaContractDocument document = contractDocuments.findById(documentId)
                .orElseThrow(() -> new OperationsNotFoundException("Signed contract document not found."));
        return new DownloadedContractDocument(document, storage.download(document.getStorageKey()));
    }

    private MediaContract require(UUID id) {
        return contracts.findById(id)
                .orElseThrow(() -> new OperationsNotFoundException("Media contract not found."));
    }

    private void generateMilestoneInvoices(MediaContract c, MediaContractRequest request, String actor) {
        String customerEmail = request.customer_email().trim();
        String customerName = request.client().trim();
        JsonNode node;
        try {
            node = mapper.readTree(c.getMilestonePaymentDates());
        } catch (JacksonException exception) {
            throw new InvalidOperationsRequestException(
                    "OPERATIONS_INVALID", "Could not read milestone payment dates.", exception);
        }
        List<UUID> ids = new ArrayList<>();
        long agreedPrice = c.getAgreedPrice();
        if (node.isArray() && node.size() > 0) {
            long total = 0;
            long share = Math.max(1, agreedPrice / node.size());
            int idx = 0;
            for (JsonNode m : node) {
                idx++;
                String label = m.isObject() && m.hasNonNull("label") ? m.get("label").asText() : ("Milestone " + idx);
                long amount = m.isObject() && m.has("amount") ? m.get("amount").asLong(share) : share;
                total += amount;
                var inv = invoices.create(new CreateInvoiceRequest(customerEmail, customerName, "MULTIMEDIA",
                        "Media contract " + c.getCode() + " - " + label, amount, InvoiceSourceType.JOB, c.getId().toString()), actor);
                ids.add(inv.id());
            }
            if (total > agreedPrice) {
                log.warn("Milestone invoice total {} exceeds agreed price {} for contract {}", total, agreedPrice, c.getCode());
            }
        } else {
            var inv = invoices.create(new CreateInvoiceRequest(customerEmail, customerName, "MULTIMEDIA",
                    "Media contract " + c.getCode() + " - " + c.getEventName(), agreedPrice, InvoiceSourceType.JOB, c.getId().toString()), actor);
            ids.add(inv.id());
        }
        c.setInvoiceIds(writeJson(ids), clock.instant());
    }

    /** Tells the assigned staff and the client when a contract is signed, starts or completes. */
    private void notifyStatus(MediaContract contract) {
        List<String> recipients = ContractRecipients.of(contract, mapper);
        String title = contract.getEventName();
        switch (contract.getStatus()) {
            case "SIGNED" -> notifications.contractSigned(contract.getId(), contract.getCode(), title, recipients);
            case "IN_PROGRESS" -> notifications.contractStarted(contract.getId(), contract.getCode(), title, recipients);
            case "COMPLETED" -> notifications.contractCompleted(contract.getId(), contract.getCode(), title, recipients);
            default -> { }
        }
    }

    private Map<String, Object> milestoneCheck(MediaContract contract) {
        JsonNode node;
        try {
            node = mapper.readTree(contract.getMilestonePaymentDates());
        } catch (RuntimeException exception) {
            node = null;
        }
        var check = ContractMilestones.check(ContractMilestones.parse(node), contract.getAgreedPrice());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("scheduledTotal", check.scheduledTotal());
        result.put("agreedPrice", check.agreedPrice());
        result.put("overScheduled", check.overScheduled());
        result.put("overBy", check.overBy());
        result.put("message", check.overScheduled()
                ? "The payment milestones add up to " + check.overBy() + " more than the agreed price."
                : null);
        return result;
    }

    private Map<String, Object> toResponse(MediaContract c, boolean includeDocument) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", c.getId()); m.put("code", c.getCode()); m.put("client", c.getClient());
        m.put("eventName", c.getEventName()); m.put("eventDate", c.getEventDate()); m.put("venue", c.getVenue());
        m.put("agreedPrice", c.getAgreedPrice()); m.put("currency", c.getCurrency());
        m.put("milestonePaymentDates", readJson(c.getMilestonePaymentDates()));
        m.put("milestoneCheck", milestoneCheck(c));
        m.put("clientEmail", c.getClientEmail());
        m.put("signedContractDocId", c.getSignedContractDocId());
        m.put("signedBy", c.getSignedBy());
        m.put("signedAt", c.getSignedAt());
        if (includeDocument) {
            m.put("signedContractDocument", documentMetadata(c));
        }
        m.put("assignedStaff", readJson(c.getAssignedStaff()));
        m.put("status", c.getStatus()); m.put("invoiceIds", readJson(c.getInvoiceIds()));
        m.put("createdBy", c.getCreatedBy()); m.put("createdAt", c.getCreatedAt()); m.put("updatedAt", c.getUpdatedAt());
        return m;
    }

    private MediaContractDocumentResponse documentMetadata(MediaContract contract) {
        UUID documentId = contract.getSignedContractDocId();
        if (documentId == null) {
            return null;
        }
        return contractDocuments.findById(documentId)
                .map(document -> toDocumentResponse(contract.getId(), document))
                .orElse(null);
    }

    private MediaContractDocumentResponse toDocumentResponse(UUID contractId, MediaContractDocument document) {
        return new MediaContractDocumentResponse(
                document.getId(),
                contractId,
                document.getName(),
                document.getOriginalFilename(),
                document.getContentType(),
                document.getFileSize(),
                document.getUploadedAt(),
                document.getUploadedBy(),
                "/api/media/contracts/" + contractId + "/document/file"
        );
    }

    private String cleanName(String name, MediaContract contract) {
        String documentName = name == null ? "" : name.trim();
        if (documentName.length() > 255) {
            throw new InvalidOperationsRequestException("The document name must be at most 255 characters.");
        }
        return documentName.isEmpty() ? "Signed contract " + contract.getCode() : documentName;
    }

    private String requireAllowedContentType(MultipartFile file) {
        if (file == null || file.isEmpty() || file.getSize() > maxFileSize) {
            throw new InvalidOperationsRequestException("The uploaded file is empty or exceeds the allowed size.");
        }
        String contentType = file.getContentType();
        if (contentType == null || contentType.isBlank()) {
            if (hasAllowedExtension(file.getOriginalFilename())) {
                return DEFAULT_CONTENT_TYPE;
            }
            throw unsupportedFileType();
        }
        String normalized = contentType.trim().toLowerCase(Locale.ROOT);
        int parameters = normalized.indexOf(';');
        if (parameters >= 0) {
            normalized = normalized.substring(0, parameters).trim();
        }
        if (ALLOWED_CONTENT_TYPES.contains(normalized)) {
            return normalized;
        }
        if (DEFAULT_CONTENT_TYPE.equals(normalized) && hasAllowedExtension(file.getOriginalFilename())) {
            return normalized;
        }
        throw unsupportedFileType();
    }

    private static InvalidOperationsRequestException unsupportedFileType() {
        return new InvalidOperationsRequestException(
                "The uploaded file type is not supported. Upload a PDF, Word document, JPG or PNG.");
    }

    private static boolean hasAllowedExtension(String filename) {
        if (filename == null) {
            return false;
        }
        int dot = filename.lastIndexOf('.');
        if (dot < 0 || dot == filename.length() - 1) {
            return false;
        }
        return ALLOWED_EXTENSIONS.contains(filename.substring(dot + 1).trim().toLowerCase(Locale.ROOT));
    }

    private static String safeFilename(String originalFilename, String fallback) {
        String filename = originalFilename == null ? "" : originalFilename;
        int separator = Math.max(filename.lastIndexOf('/'), filename.lastIndexOf('\\'));
        if (separator >= 0) {
            filename = filename.substring(separator + 1);
        }
        filename = filename.replaceAll("[\\p{Cntrl}]+", " ").trim();
        if (filename.isEmpty()) {
            return fallback;
        }
        return filename.length() <= 255 ? filename : filename.substring(0, 255);
    }

    private void deleteAfterFailure(String reference, RuntimeException originalException) {
        try {
            storage.delete(reference);
        } catch (RuntimeException cleanupException) {
            originalException.addSuppressed(cleanupException);
        }
    }

    private String writeJson(Object n) {
        try { return n instanceof String s ? s : mapper.writeValueAsString(n); }
        catch (JacksonException exception) {
            throw new InvalidOperationsRequestException(
                    "OPERATIONS_INVALID", "Could not serialize media contract data.", exception);
        }
    }
    private Object readJson(String s) { if (s==null||s.isBlank()) return List.of(); try { return mapper.readTree(s); } catch (Exception e) { return s; } }
    private static String clean(String v){ if(v==null) return null; String t=v.trim(); return t.isEmpty()?null:t; }

    public record DownloadedContractDocument(MediaContractDocument document, InputStream content) {}
}
