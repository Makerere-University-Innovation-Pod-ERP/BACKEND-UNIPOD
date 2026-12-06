package org.unipod.unipoderpbackend.service.submission;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.unipod.unipoderpbackend.dto.reception.ReceptionQueueResponse;
import org.unipod.unipoderpbackend.dto.sector.SectorResponse;
import org.unipod.unipoderpbackend.dto.submission.CaseFileResponse;
import org.unipod.unipoderpbackend.dto.submission.CaseStageHistoryResponse;
import org.unipod.unipoderpbackend.dto.submission.ConfirmProjectRequest;
import org.unipod.unipoderpbackend.dto.submission.CreateDocumentRequest;
import org.unipod.unipoderpbackend.dto.submission.CreateSubmissionRequest;
import org.unipod.unipoderpbackend.dto.submission.DocumentResponse;
import org.unipod.unipoderpbackend.dto.submission.DraftSubmissionRequest;
import org.unipod.unipoderpbackend.dto.submission.MissingItemRequest;
import org.unipod.unipoderpbackend.dto.submission.MissingItemResponse;
import org.unipod.unipoderpbackend.dto.submission.MissingDocsQueueItem;
import org.unipod.unipoderpbackend.dto.submission.MissingDocsQueueResponse;
import org.unipod.unipoderpbackend.dto.submission.RejectSubmissionRequest;
import org.unipod.unipoderpbackend.dto.submission.ReplySubmissionRequest;
import org.unipod.unipoderpbackend.dto.submission.RequestInfoAliasRequest;
import org.unipod.unipoderpbackend.dto.submission.RequestInformationRequest;
import org.unipod.unipoderpbackend.dto.submission.SubmissionConfirmationResponse;
import org.unipod.unipoderpbackend.dto.submission.SubmissionResponse;
import org.unipod.unipoderpbackend.dto.submission.SubmitterDraftResponse;
import org.unipod.unipoderpbackend.dto.submission.SubmitterPendingAction;
import org.unipod.unipoderpbackend.dto.submission.SubmitterSubmissionResponse;
import org.unipod.unipoderpbackend.dto.submission.SubmitterTab;
import org.unipod.unipoderpbackend.exception.submission.InvalidSubmissionException;
import org.unipod.unipoderpbackend.exception.submission.SubmissionConflictException;
import org.unipod.unipoderpbackend.exception.submission.SubmissionNotFoundException;
import org.unipod.unipoderpbackend.model.sector.Sector;
import org.unipod.unipoderpbackend.model.submission.CaseStageHistory;
import org.unipod.unipoderpbackend.model.submission.DocumentStatus;
import org.unipod.unipoderpbackend.model.submission.DocumentType;
import org.unipod.unipoderpbackend.model.submission.MissingItem;
import org.unipod.unipoderpbackend.model.submission.MissingItemKind;
import org.unipod.unipoderpbackend.model.submission.MissingItemStatus;
import org.unipod.unipoderpbackend.model.submission.RecommendationLetterStatus;
import org.unipod.unipoderpbackend.model.submission.ServiceRequester;
import org.unipod.unipoderpbackend.model.submission.Submission;
import org.unipod.unipoderpbackend.model.submission.SubmissionCategory;
import org.unipod.unipoderpbackend.model.submission.SubmissionDocument;
import org.unipod.unipoderpbackend.model.submission.SubmissionStage;
import org.unipod.unipoderpbackend.model.submission.SubmissionForwardedEvent;
import org.unipod.unipoderpbackend.model.improvement.RefinementRequest;
import org.unipod.unipoderpbackend.repository.dashboard.PipelineMetricsRepository;
import org.unipod.unipoderpbackend.repository.submission.CaseStageHistoryRepository;
import org.unipod.unipoderpbackend.repository.submission.MissingItemRepository;
import org.unipod.unipoderpbackend.repository.submission.NotificationOutbox;
import org.unipod.unipoderpbackend.repository.submission.SubmissionCodeAliasRepository;
import org.unipod.unipoderpbackend.repository.submission.SubmissionDocumentRepository;
import org.unipod.unipoderpbackend.repository.submission.SubmissionRepository;
import org.unipod.unipoderpbackend.service.audit.AuditTrail;
import org.unipod.unipoderpbackend.service.sector.SectorService;
import org.unipod.unipoderpbackend.util.CaseCodeGenerator;

@Service
public class SubmissionService {
    private static final ZoneId CASE_CODE_ZONE = ZoneId.of("Africa/Kampala");
    /**
     * Stages in which a brief has left the submitter's draft and can be
     * treated as routed to a destination department.
     */
    private static final Set<SubmissionStage> ROUTED_STAGES = Set.of(
            SubmissionStage.SUBMITTED,
            SubmissionStage.AWAITING_INFORMATION,
            SubmissionStage.FORWARDED,
            SubmissionStage.IN_FACT_FINDING,
            SubmissionStage.READY_FOR_REVIEW,
            SubmissionStage.IN_REVIEW,
            SubmissionStage.IMPROVEMENT_REQUESTED,
            SubmissionStage.RESUBMITTED,
            SubmissionStage.CONFIRMED_AS_PROJECT,
            SubmissionStage.AWAITING_PAYMENT,
            SubmissionStage.IN_PROGRESS,
            SubmissionStage.COMPLETED
    );
    private static final Instant FAR_FUTURE = Instant.parse("9999-12-31T23:59:59Z");
    private static final String DEFAULT_DEPARTMENT = "Innovation";

    private final SubmissionRepository submissions;
    private final SubmissionCodeAliasRepository codeAliases;
    private final CaseStageHistoryRepository stageHistory;
    private final CaseCodeGenerator caseCodeGenerator;
    private final SubmissionDocumentRepository documents;
    private final MissingItemRepository missingItems;
    private final NotificationOutbox notificationOutbox;
    private final PipelineMetricsRepository metrics;
    private final SectorService sectorsCatalog;
    private final ReceptionChecklistService receptionChecklists;
    private final RefinementRequestService refinementRequests;
    private final UploadedDocumentService uploadedDocuments;
    private final AuditTrail auditTrail;
    private final SubmitterProgressNotificationService progressNotifications;
    private final String receptionEmail;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    @Autowired
    public SubmissionService(
            SubmissionRepository submissions,
            SubmissionCodeAliasRepository codeAliases,
            CaseStageHistoryRepository stageHistory,
            CaseCodeGenerator caseCodeGenerator,
            SubmissionDocumentRepository documents,
            MissingItemRepository missingItems,
            NotificationOutbox notificationOutbox,
            PipelineMetricsRepository metrics,
            SectorService sectorsCatalog,
            ReceptionChecklistService receptionChecklists,
            RefinementRequestService refinementRequests,
            UploadedDocumentService uploadedDocuments,
            AuditTrail auditTrail,
            SubmitterProgressNotificationService progressNotifications,
            @Value("${notifications.reception.email:}")
            String receptionEmail,
            Clock clock,
            ApplicationEventPublisher events
    ) {
        this.submissions = submissions;
        this.codeAliases = codeAliases;
        this.stageHistory = stageHistory;
        this.caseCodeGenerator = caseCodeGenerator;
        this.documents = documents;
        this.missingItems = missingItems;
        this.notificationOutbox = notificationOutbox;
        this.metrics = metrics;
        this.sectorsCatalog = sectorsCatalog;
        this.receptionChecklists = receptionChecklists;
        this.refinementRequests = refinementRequests;
        this.uploadedDocuments = uploadedDocuments;
        this.auditTrail = auditTrail;
        this.progressNotifications = progressNotifications;
        this.receptionEmail = receptionEmail;
        this.clock = clock;
        this.events = events;
    }

    @Transactional
    public SubmissionResponse create(CreateSubmissionRequest request, String actor) {
        return create(request, actor, false);
    }

    @Transactional
    public SubmissionResponse create(CreateSubmissionRequest request, String actor, boolean submitter) {
        requireSubmitterRecommendationStatus(request, submitter);
        requireCategoryDetails(request);

        Instant now = clock.instant();
        String submitterId = submitter || request.submitterId() == null || request.submitterId().isBlank()
                ? actor
                : request.submitterId().trim();
        String submitterEmail = submitter
                ? actor
                : clean(request.submitterEmail()) == null
                        ? emailFromSubmitterId(request.submitterId())
                        : request.submitterEmail().trim();
        Submission submission = new Submission(
                UUID.randomUUID(),
                request.category(),
                request.title().trim(),
                request.purpose().trim(),
                request.problemAddressed().trim(),
                actor,
                submitterId,
                clean(request.studentNumber()),
                clean(request.programme()),
                clean(request.supervisor()),
                request.recommendationLetterStatus(),
                submitterEmail,
                submitter ? null : clean(request.submitterName()),
                now
        );
        applyIntakeDetails(submission, request);
        submission.assignTrackingReference(caseCodeGenerator.next(
                request.category(),
                caseYear(now)
        ));
        submissions.save(submission);
        progressNotifications.stageEntered(submission, null, SubmissionStage.DRAFT);
        stageHistory.save(new CaseStageHistory(
                UUID.randomUUID(),
                submission.getId(),
                null,
                SubmissionStage.DRAFT,
                actor,
                now
        ));
        auditTrail.record(actor, "submission.created", submission.getId(), null, AuditTrail.details(
                "stage", submission.getStage().name(),
                "category", submission.getCategory().name(),
                "code", submission.getCode()
        ));
        return SubmissionResponse.from(submission);
    }

    /**
     * Saves a new brief as a draft. Drafts carry no tracking reference, are not
     * visible in the reception queue, and may have empty content until the
     * submitter completes the form.
     */
    @Transactional
    public SubmissionResponse createDraft(DraftSubmissionRequest request, String actor, boolean submitter) {
        if (submitter) {
            requireSubmitterRecommendationStatus(request.recommendationLetterStatus());
        } else {
            requireValidSubmitterEmail(request.submitterEmail());
        }
        if (request.category() == null) {
            throw new InvalidSubmissionException("Choose a submission category to start a draft.");
        }
        requireDraftCategoryDetails(
                request.category(),
                request.studentNumber(),
                request.programme(),
                request.supervisor(),
                request.recommendationLetterStatus(),
                request.serviceRequested(),
                request.serviceRequester(),
                request.department(),
                request.expectedResult()
        );
        Instant now = clock.instant();
        String submitterId = submitter || clean(request.submitterId()) == null
                ? actor
                : request.submitterId().trim();
        String submitterEmail = submitter
                ? actor
                : clean(request.submitterEmail()) == null
                        ? emailFromSubmitterId(request.submitterId())
                        : request.submitterEmail().trim();
        Submission submission = new Submission(
                UUID.randomUUID(),
                request.category(),
                valueOrEmpty(request.title()),
                valueOrEmpty(request.purpose()),
                valueOrEmpty(request.problemAddressed()),
                actor,
                submitterId,
                clean(request.studentNumber()),
                clean(request.programme()),
                clean(request.supervisor()),
                request.recommendationLetterStatus(),
                submitterEmail,
                submitter ? null : clean(request.submitterName()),
                now
        );
        applyIntakeDetails(submission, request);
        submissions.save(submission);
        progressNotifications.stageEntered(submission, null, SubmissionStage.DRAFT);
        stageHistory.save(new CaseStageHistory(
                UUID.randomUUID(),
                submission.getId(),
                null,
                SubmissionStage.DRAFT,
                actor,
                now
        ));
        auditTrail.record(actor, "submission.draft_created", submission.getId(), null, AuditTrail.details(
                "stage", submission.getStage().name(),
                "category", submission.getCategory().name()
        ));
        return SubmissionResponse.from(submission);
    }

    /**
     * Applies an autosave request to a draft. Only fields present in the request
     * are changed; a draft that has already been submitted returns 409.
     */
    @Transactional
    public SubmissionResponse patchDraft(UUID id, DraftSubmissionRequest request, String actor, boolean submitter) {
        if (submitter) {
            requireSubmitterRecommendationStatus(request.recommendationLetterStatus());
        } else {
            requireValidSubmitterEmail(request.submitterEmail());
        }
        Submission submission = submissions.findByIdForUpdate(id)
                .orElseThrow(() -> new SubmissionNotFoundException(id));
        requireDraftOwner(submission, actor);
        requireSubmitterOwnership(submission, actor, submitter);
        if (request.category() != null && submission.getCategory() != request.category()) {
            throw new InvalidSubmissionException("The submission category cannot be changed after creation.");
        }
        requireDraftCategoryDetails(
                submission.getCategory(),
                request.studentNumber(),
                request.programme(),
                request.supervisor(),
                request.recommendationLetterStatus(),
                request.serviceRequested(),
                request.serviceRequester(),
                request.department(),
                request.expectedResult()
        );
        Instant now = clock.instant();
        submission.patchDraft(
                request.title(),
                request.purpose(),
                request.problemAddressed(),
                request.studentNumber(),
                request.programme(),
                request.supervisor(),
                request.recommendationLetterStatus(),
                request.submitterPhone(),
                request.serviceRequested(),
                request.serviceRequester(),
                request.department(),
                request.expectedResult(),
                request.preferredAt(),
                request.acceptedRulesVersion(),
                submitter ? null : request.submitterEmail(),
                submitter ? null : request.submitterName(),
                now
        );
        submissions.flush();
        auditTrail.record(actor, "submission.draft_updated", submission.getId(), null, AuditTrail.details(
                "stage", submission.getStage().name()
        ));
        return SubmissionResponse.from(submission);
    }

    @Transactional
    public SubmissionResponse updateDraft(UUID id, CreateSubmissionRequest request, String actor, boolean submitter) {
        requireSubmitterRecommendationStatus(request, submitter);
        requireCategoryDetails(request);
        Submission submission = submissions.findByIdForUpdate(id)
                .orElseThrow(() -> new SubmissionNotFoundException(id));
        requireDraftOwner(submission, actor);
        requireSubmitterOwnership(submission, actor, submitter);
        if (submission.getCategory() != request.category()) {
            throw new InvalidSubmissionException("The submission category cannot be changed after creation.");
        }
        Instant now = clock.instant();
        submission.updateDraft(
                request.title().trim(),
                request.purpose().trim(),
                request.problemAddressed().trim(),
                clean(request.studentNumber()),
                clean(request.programme()),
                clean(request.supervisor()),
                request.recommendationLetterStatus(),
                now
        );
        applyIntakeDetails(submission, request);
        if (submitter) {
            submission.clearInformationRequest();
            resolveOpenInformationItems(submission.getId(), actor, now);
        } else {
            if (request.submitterEmail() != null && !request.submitterEmail().isBlank()) {
                submission.updateSubmitterEmail(request.submitterEmail().trim());
            }
            if (request.submitterName() != null) {
                submission.updateSubmitterName(request.submitterName());
            }
        }
        submissions.flush();
        auditTrail.record(actor, "submission.updated", submission.getId(), null, AuditTrail.details(
                "stage", submission.getStage().name(),
                "title", submission.getTitle()
        ));
        return SubmissionResponse.from(submission);
    }

    /**
     * Registers a draft on behalf of reception. Retained for the assisted and
     * legacy intake flow; submitter-created briefs use {@link #submit}.
     */
    @Transactional
    public SubmissionResponse register(UUID id, String actor) {
        Submission submission = submissions.findByIdForUpdate(id)
                .orElseThrow(() -> new SubmissionNotFoundException(id));
        Instant receivedAt = clock.instant();
        SubmissionStage previousStage = submission.getStage();
        int year = caseYear(receivedAt);
        String code = submission.getCode() == null
                ? caseCodeGenerator.next(submission.getCategory(), year)
                : submission.getCode();
        submission.register(code, receivedAt, actor);
        progressNotifications.stageEntered(submission, previousStage, SubmissionStage.SUBMITTED);
        stageHistory.save(new CaseStageHistory(
                UUID.randomUUID(),
                submission.getId(),
                previousStage,
                SubmissionStage.SUBMITTED,
                actor,
                receivedAt
        ));
        auditTrail.record(actor, "submission.registered", submission.getId(),
                AuditTrail.details("stage", previousStage.name()),
                AuditTrail.details("stage", SubmissionStage.SUBMITTED.name(), "code", submission.getCode()));
        submissions.flush();
        return SubmissionResponse.from(submission);
    }

    /**
     * Moves a draft into the submitter-facing intake queue. This is the
     * submitter's own action and allocates the tracking reference when one is
     * still missing.
     */
    @Transactional
    public SubmissionResponse submit(UUID id, String actor, boolean submitter) {
        Submission submission = submissions.findByIdForUpdate(id)
                .orElseThrow(() -> new SubmissionNotFoundException(id));
        requireSubmitterOwnership(submission, actor, submitter);
        Instant now = clock.instant();
        SubmissionStage previousStage = submission.getStage();
        String code = submission.getCode() == null
                ? caseCodeGenerator.next(submission.getCategory(), caseYear(now))
                : submission.getCode();
        submission.submit(code, now);
        progressNotifications.stageEntered(submission, previousStage, SubmissionStage.SUBMITTED);
        stageHistory.save(new CaseStageHistory(
                UUID.randomUUID(),
                submission.getId(),
                previousStage,
                SubmissionStage.SUBMITTED,
                actor,
                now
        ));
        notifySubmitter(
                submission,
                "submission.submitted",
                "Submission " + submission.getCode() + " received",
                "Your brief has been submitted for reception review.",
                actor,
                now
        );
        notifyReception(
                submission,
                "submission.submitted",
                "New brief " + submission.getCode() + " submitted",
                "A brief has been submitted and is waiting in the reception queue.",
                actor,
                now
        );
        auditTrail.record(actor, "submission.submitted", submission.getId(),
                AuditTrail.details("stage", previousStage.name()),
                AuditTrail.details("stage", SubmissionStage.SUBMITTED.name(), "code", submission.getCode()));
        submissions.flush();
        return SubmissionResponse.from(submission);
    }

    /** Records a submitter's information reply or improved brief version. */
    @Transactional
    public SubmissionResponse reply(UUID id, ReplySubmissionRequest request, String actor) {
        return reply(id, request, actor, false);
    }

    @Transactional
    public SubmissionResponse submitImprovedVersion(UUID id, ReplySubmissionRequest request, String actor) {
        return reply(id, request, actor, true);
    }

    private SubmissionResponse reply(
            UUID id,
            ReplySubmissionRequest request,
            String actor,
            boolean improvedVersionOnly
    ) {
        Submission submission = submissions.findByIdForUpdate(id)
                .orElseThrow(() -> new SubmissionNotFoundException(id));
        requireSubmitterReplyOwnership(submission, actor);
        if (improvedVersionOnly && submission.getStage() != SubmissionStage.IMPROVEMENT_REQUESTED) {
            throw new SubmissionConflictException("Only a brief awaiting improvement can receive an improved version.");
        }
        requireSubmitterRecommendationStatus(request.recommendationLetterStatus());
        Instant now = clock.instant();
        SubmissionStage previousStage = submission.getStage();
        boolean improvementReply = previousStage == SubmissionStage.IMPROVEMENT_REQUESTED;
        RefinementRequest openRefinement = previousStage == SubmissionStage.IMPROVEMENT_REQUESTED
                ? refinementRequests.findOpenRequest(submission.getId()).orElse(null)
                : null;
        String note = clean(request.note());
        if (openRefinement != null && note == null) {
            throw new InvalidSubmissionException("Describe what changed in the improved version.");
        }
        submission.applyReplyDetails(
                clean(request.title()),
                clean(request.purpose()),
                clean(request.problemAddressed()),
                clean(request.studentNumber()),
                clean(request.programme()),
                clean(request.supervisor()),
                request.recommendationLetterStatus(),
                clean(request.submitterPhone()),
                clean(request.serviceRequested()),
                clean(request.department()),
                clean(request.expectedResult()),
                request.preferredAt(),
                now
        );
        submission.reply(now);
        SubmissionStage resultingStage = submission.getStage();
        note = note == null ? "Submitter replied with the requested information." : note;
        if (openRefinement != null) {
            refinementRequests.recordResponse(submission, openRefinement, actor, note, now);
        }
        stageHistory.save(new CaseStageHistory(
                UUID.randomUUID(),
                submission.getId(),
                previousStage,
                resultingStage,
                actor,
                note,
                now
        ));
        if (!improvementReply) {
            resolveOpenInformationItems(submission.getId(), actor, now);
        }
        notifySubmitter(
                submission,
                improvementReply ? "submission.improved_version_received" : "submission.reply_received",
                (improvementReply ? "Improved version received for submission " : "Reply received for submission ")
                        + submission.getCode(),
                improvementReply
                        ? "Your improved version has been received and is awaiting coordinator review."
                        : "Your reply has been received and the brief is back with reception.",
                actor,
                now
        );
        if (!improvementReply) {
            notifyReception(
                    submission,
                    "submission.reply_received",
                    "Reply received for " + submission.getCode(),
                    "The submitter replied with the requested information; the brief is back in the reception queue.",
                    actor,
                    now
            );
        }
        auditTrail.record(actor, improvementReply ? "submission.improved_version_submitted" : "submission.replied",
                submission.getId(),
                AuditTrail.details("stage", previousStage.name()),
                AuditTrail.details(
                        "stage", resultingStage.name(),
                        "briefVersion", submission.getBriefVersion()
                ));
        submissions.flush();
        return SubmissionResponse.from(submission);
    }

    @Transactional
    public SubmissionResponse confirmAsProject(UUID id, ConfirmProjectRequest request, String actor) {
        Submission submission = submissions.findByIdForUpdate(id)
                .orElseThrow(() -> new SubmissionNotFoundException(id));
        if (submission.getStage() == SubmissionStage.SUBMITTED) {
            receptionChecklists.requireComplete(id);
        }
        Instant now = clock.instant();
        SubmissionStage previousStage = submission.getStage();
        String projectCode = clean(request.projectCode());
        if (projectCode == null) {
            projectCode = caseCodeGenerator.nextProject(submission.getCategory(), caseYear(now));
        } else {
            requireManualProjectCode(projectCode);
        }
        submission.confirmAsProject(projectCode, clean(request.note()), actor, now);
        stageHistory.save(new CaseStageHistory(
                UUID.randomUUID(),
                submission.getId(),
                previousStage,
                SubmissionStage.CONFIRMED_AS_PROJECT,
                actor,
                clean(request.note()),
                now
        ));
        notifySubmitter(
                submission,
                "submission.confirmed_as_project",
                "Submission " + submission.getCode() + " confirmed as a project",
                "Your brief has been confirmed as project " + projectCode + ".",
                actor,
                now
        );
        auditTrail.record(actor, "submission.confirmed", submission.getId(),
                AuditTrail.details("stage", previousStage.name()),
                AuditTrail.details(
                        "stage", SubmissionStage.CONFIRMED_AS_PROJECT.name(),
                        "projectCode", projectCode
                ));
        submissions.flush();
        return SubmissionResponse.from(submission);
    }

    @Transactional
    public SubmissionResponse reject(UUID id, RejectSubmissionRequest request, String actor) {
        Submission submission = submissions.findByIdForUpdate(id)
                .orElseThrow(() -> new SubmissionNotFoundException(id));
        Instant now = clock.instant();
        SubmissionStage previousStage = submission.getStage();
        submission.reject(request.reason(), now);
        stageHistory.save(new CaseStageHistory(
                UUID.randomUUID(),
                submission.getId(),
                previousStage,
                SubmissionStage.CLOSED,
                actor,
                clean(request.reason()),
                now
        ));
        notifySubmitter(
                submission,
                "submission.rejected",
                "Submission " + submission.getCode() + " not taken forward",
                "Your brief was not taken forward. Reason: " + request.reason().trim(),
                actor,
                now
        );
        auditTrail.record(actor, "submission.rejected", submission.getId(),
                AuditTrail.details("stage", previousStage.name()),
                AuditTrail.details(
                        "stage", SubmissionStage.CLOSED.name(),
                        "reason", clean(request.reason())
                ));
        submissions.flush();
        return SubmissionResponse.from(submission);
    }

    @Transactional
    public SubmissionResponse forward(UUID id, UUID sectorId, String actor) {
        return forward(id, sectorId, null, actor);
    }

    @Transactional
    public SubmissionResponse forward(UUID id, UUID sectorId, String note, String actor) {
        Submission submission = submissions.findByIdForUpdate(id)
                .orElseThrow(() -> new SubmissionNotFoundException(id));
        Sector sector = sectorsCatalog.requireActive(sectorId);
        Instant now = clock.instant();
        receptionChecklists.requireComplete(id);
        if (submission.getStage() == SubmissionStage.DRAFT) {
            SubmissionStage draftStage = submission.getStage();
            String code = submission.getCode() == null
                    ? caseCodeGenerator.next(submission.getCategory(), caseYear(now))
                    : submission.getCode();
            submission.register(code, now, actor);
            progressNotifications.stageEntered(submission, draftStage, SubmissionStage.SUBMITTED);
            stageHistory.save(new CaseStageHistory(
                    UUID.randomUUID(),
                    submission.getId(),
                    draftStage,
                    SubmissionStage.SUBMITTED,
                    actor,
                    now
            ));
        }
        SubmissionStage previousStage = submission.getStage();
        submission.forward(sector, note, actor, now);
        progressNotifications.stageEntered(submission, previousStage, SubmissionStage.FORWARDED);
        events.publishEvent(new SubmissionForwardedEvent(submission, sector, actor, now));
        stageHistory.save(new CaseStageHistory(
                UUID.randomUUID(),
                submission.getId(),
                previousStage,
                SubmissionStage.FORWARDED,
                actor,
                clean(note),
                now
        ));
        notificationOutbox.recordForwarded(new NotificationOutbox.ForwardedNotification(
                submission.getId(),
                sectorId,
                sector.getName(),
                sector.getNotificationEmail(),
                submission.getTitle(),
                submission.getCode(),
                actor,
                now
        ));
        notifySubmitter(
                submission,
                "submission.forwarded_copy",
                "Submission " + submission.getCode() + " forwarded",
                "Your brief has been forwarded to " + sector.getName() + " for assessment.",
                actor,
                now
        );
        auditTrail.record(actor, "submission.forwarded", submission.getId(),
                AuditTrail.details("stage", previousStage.name()),
                AuditTrail.details(
                        "stage", SubmissionStage.FORWARDED.name(),
                        "sectorId", sectorId,
                        "sector", sector.getName()
                ));
        submissions.flush();
        return SubmissionResponse.from(submission);
    }

    @Transactional
    public SubmissionResponse requestInformation(
            UUID id,
            RequestInformationRequest request,
            org.springframework.security.core.Authentication authentication
    ) {
        Submission submission = submissions.findVisibleByIdForUpdate(
                        id,
                        SubmissionVisibility.scope(authentication),
                        authentication.getName()
                )
                .orElseThrow(() -> new SubmissionNotFoundException(id));
        String actor = authentication.getName();
        Instant now = clock.instant();
        List<MissingItemRequest> requestedItems = request.items() == null
                ? List.of()
                : request.items();
        String note = clean(request.note());
        String reason = clean(request.reason());
        if (note == null && reason == null && requestedItems.isEmpty()) {
            throw new InvalidSubmissionException(
                    "A reason or at least one missing item is required when requesting more information."
            );
        }
        if (!isEmailAddress(submission.getSubmitterEmail())) {
            throw new InvalidSubmissionException(
                    "A submitter email address is required before requesting more information."
            );
        }
        String summary = note != null
                ? note
                : reason != null ? reason : summarize(requestedItems);
        SubmissionStage previousStage = submission.getStage();
        submission.requestInformation(summary, actor, now);
        SubmissionStage resultingStage = submission.getStage();
        stageHistory.save(new CaseStageHistory(
                UUID.randomUUID(),
                submission.getId(),
                previousStage,
                resultingStage,
                actor,
                summary,
                now
        ));
        for (MissingItemRequest item : requestedItems) {
            missingItems.save(createMissingItem(submission.getId(), item, actor, now));
        }
        notificationOutbox.recordInformationRequested(
                submission.getId(),
                submission.getCode(),
                submission.getSubmitterId(),
                submission.getSubmitterEmail(),
                summary,
                actor,
                now
        );
        auditTrail.record(actor, "submission.information_requested", submission.getId(),
                AuditTrail.details("stage", previousStage.name()),
                AuditTrail.details(
                        "stage", resultingStage.name(),
                        "requestedItems", requestedItems.size(),
                        "summary", summary
                ));
        submissions.flush();
        return SubmissionResponse.from(submission);
    }

    private static String summarize(List<MissingItemRequest> items) {
        String summary = items.stream()
                .map(MissingItemRequest::label)
                .filter(label -> label != null && !label.isBlank())
                .map(String::trim)
                .collect(java.util.stream.Collectors.joining("; "));
        if (summary.isBlank()) {
            throw new InvalidSubmissionException("A label is required for every missing item.");
        }
        return summary.length() <= 2000 ? summary : summary.substring(0, 2000);
    }

    /**
     * Frontend aliases for the request-more-information action. Each label in
     * {@code missing_items} becomes one requested line; the shared reason, due
     * date and message are applied to every line.
     */
    @Transactional
    public SubmissionResponse requestInformation(
            UUID id,
            RequestInfoAliasRequest request,
            org.springframework.security.core.Authentication authentication
    ) {
        Instant dueAt = request.dueDate() == null
                ? null
                : request.dueDate().atTime(23, 59).atZone(CASE_CODE_ZONE).toInstant();
        List<MissingItemRequest> items = request.missingItems() == null
                ? List.of()
                : request.missingItems().stream()
                        .filter(label -> label != null && !label.isBlank())
                        .map(label -> new MissingItemRequest(
                                label.trim(),
                                null,
                                null,
                                clean(request.reason()),
                                dueAt,
                                clean(request.message())
                        ))
                        .toList();
        String note = clean(request.message());
        return requestInformation(
                id,
                new RequestInformationRequest(note, items, clean(request.reason())),
                authentication
        );
    }

    @Transactional(readOnly = true)
    public SubmissionConfirmationResponse confirmation(UUID id, org.springframework.security.core.Authentication authentication) {
        Submission submission = submissions.findVisibleById(
                        id,
                        SubmissionVisibility.scope(authentication),
                        authentication.getName()
                )
                .orElseThrow(() -> new SubmissionNotFoundException(id));
        UUID destinationId = submission.getResponsibleSectorId();
        String destinationName = submission.getResponsibleSectorName();
        String whatsappGroupUrl = submission.getResponsibleSectorWhatsappGroupUrl();
        if (destinationId == null
                && ROUTED_STAGES.contains(submission.getStage())
                && clean(submission.getDepartment()) != null) {
            Sector suggested = sectorsCatalog.activeSectorByName(submission.getDepartment())
                    .orElse(null);
            if (suggested != null) {
                destinationId = suggested.getId();
                destinationName = suggested.getName();
                whatsappGroupUrl = suggested.getWhatsappGroupUrl();
            }
        }
        return new SubmissionConfirmationResponse(
                submission.getId(),
                submission.getCode(),
                submission.getSubmittedAt(),
                destinationId,
                destinationName == null ? submission.getDepartment() : destinationName,
                whatsappGroupUrl
        );
    }

    @Transactional
    public SubmissionResponse advance(UUID id, SubmissionStage targetStage, String actor) {
        Submission submission = submissions.findByIdForUpdate(id)
                .orElseThrow(() -> new SubmissionNotFoundException(id));
        Instant now = clock.instant();
        SubmissionStage previousStage = submission.getStage();
        submission.advanceTo(targetStage, now);
        stageHistory.save(new CaseStageHistory(
                UUID.randomUUID(),
                submission.getId(),
                previousStage,
                targetStage,
                actor,
                now
        ));
        auditTrail.record(actor, "submission.transitioned", submission.getId(),
                AuditTrail.details("stage", previousStage.name()),
                AuditTrail.details("stage", targetStage.name()));
        submissions.flush();
        return SubmissionResponse.from(submission);
    }

    @Transactional
    public DocumentResponse addDocument(UUID id, CreateDocumentRequest request, String actor) {
        return addDocument(id, request, actor, false);
    }

    @Transactional
    public DocumentResponse addDocument(UUID id, CreateDocumentRequest request, String actor, boolean submitter) {
        requireSubmitterDocumentStatus(request.status(), submitter);
        Submission submission = submissions.findByIdForUpdate(id)
                .orElseThrow(() -> new SubmissionNotFoundException(id));
        requireSubmitterDocumentOwnership(submission, actor, submitter);
        String fileReference = clean(request.fileReference());
        if (fileReference != null && !fileReference.matches("[A-Za-z0-9_-]{1,256}")) {
            throw new InvalidSubmissionException("The file reference is invalid.");
        }
        Instant now = clock.instant();
        submission.touch(now);
        DocumentType documentType = request.documentType() == null
                ? DocumentType.OTHER
                : request.documentType();
        long nextVersion = documents.maxVersion(id, documentType) + 1;
        long version = request.version() == null ? nextVersion : request.version();
        if (version != nextVersion) {
            throw new InvalidSubmissionException(
                    "Document versions must increase by exactly one for each document type."
            );
        }
        SubmissionDocument document = new SubmissionDocument(
                UUID.randomUUID(),
                id,
                request.name().trim(),
                documentType,
                request.status(),
                fileReference,
                null,
                null,
                null,
                actor,
                now
        );
        document.assignVersion(version);
        documents.save(document);
        resolveOpenDocumentItems(id, documentType, document.getName(), actor, now);
        auditTrail.record(actor, "submission.document_added", submission.getId(), null, AuditTrail.details(
                "name", document.getName(),
                "documentType", documentType.name(),
                "status", request.status().name(),
                "version", version
        ));
        documents.flush();
        return DocumentResponse.from(document);
    }

    @Transactional(readOnly = true)
    public Page<SubmissionResponse> all(Pageable pageable) {
        return submissions.findAllByOrderByUpdatedAtDescIdAsc(pageable).map(SubmissionResponse::from);
    }

    @Transactional(readOnly = true)
    public Page<SubmissionResponse> search(
            SubmissionCategory category,
            SubmissionStage stage,
            UUID sectorId,
            String query,
            LocalDate receivedFrom,
            LocalDate receivedTo,
            Pageable pageable,
            org.springframework.security.core.Authentication authentication
    ) {
        validateDateRange(receivedFrom, receivedTo);
        String scope = SubmissionVisibility.scope(authentication);
        boolean dateFiltered = receivedFrom != null || receivedTo != null;
        return submissions.searchVisible(
                category,
                stage,
                sectorId,
                escapeLike(clean(query)),
                dateFiltered,
                receivedFrom == null ? Instant.EPOCH : startOfDay(receivedFrom),
                receivedTo == null ? FAR_FUTURE : startOfDayExclusive(receivedTo),
                scope,
                authentication.getName(),
                pageable
        ).map(SubmissionResponse::from);
    }

    @Transactional(readOnly = true)
    public Page<SubmissionResponse> searchByCodeOrTitle(
            String query,
            Pageable pageable,
            org.springframework.security.core.Authentication authentication
    ) {
        if (query == null || query.isBlank()) {
            throw new InvalidSubmissionException("The search code is required.");
        }
        String scope = SubmissionVisibility.scope(authentication);
        String principal = authentication.getName();
        String term = query.trim();
        String normalised = term.toUpperCase(Locale.ROOT);
        Submission exact = submissions.findVisibleByCode(normalised, scope, principal)
                .orElse(null);
        if (exact == null) {
            exact = codeAliases.findSubmissionIdByAlias(normalised)
                    .flatMap(id -> submissions.findVisibleById(id, scope, principal))
                    .orElse(null);
        }
        if (exact != null) {
            if (pageable.getOffset() > 0) {
                return new org.springframework.data.domain.PageImpl<>(
                        List.of(), pageable, 1
                );
            }
            return new org.springframework.data.domain.PageImpl<>(
                    List.of(SubmissionResponse.from(exact)),
                    pageable,
                    1
            );
        }
        return submissions.searchVisible(
                null, null, null, escapeLike(term), false, Instant.EPOCH, FAR_FUTURE,
                scope, principal, pageable
        ).map(SubmissionResponse::from);
    }

    private static void validateDateRange(LocalDate receivedFrom, LocalDate receivedTo) {
        if (receivedFrom != null && receivedTo != null && receivedFrom.isAfter(receivedTo)) {
            throw new InvalidSubmissionException("The received date range is invalid.");
        }
    }

    private static Instant startOfDay(LocalDate date) {
        return date == null ? null : date.atStartOfDay(CASE_CODE_ZONE).toInstant();
    }

    private static Instant startOfDayExclusive(LocalDate date) {
        return date == null ? null : date.plusDays(1).atStartOfDay(CASE_CODE_ZONE).toInstant();
    }

    @Transactional
    public SubmissionResponse assignReviewer(UUID id, String subject) {
        Submission submission = submissions.findByIdForUpdate(id)
                .orElseThrow(() -> new SubmissionNotFoundException(id));
        submission.assignReviewer(subject, clock.instant());
        return SubmissionResponse.from(submission);
    }

    private static String escapeLike(String value) {
        if (value == null) {
            return null;
        }
        return value.replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }

    @Transactional(readOnly = true)
    public Page<SubmissionResponse> mine(String actor, Pageable pageable) {
        return submissions.findAllByRegisteredByOrderByUpdatedAtDescIdAsc(actor, pageable)
                .map(SubmissionResponse::from);
    }

    @Transactional(readOnly = true)
    public Page<SubmitterSubmissionResponse> forSubmitter(
            String submitterId,
            SubmitterTab tab,
            Pageable pageable
    ) {
        Page<Submission> page;
        if (tab == SubmitterTab.BRIEFS) {
            page = submissions.findAllBySubmitterIdAndCategoryNotOrderByUpdatedAtDescIdAsc(
                    submitterId, SubmissionCategory.SERVICE_REQUEST, pageable
            );
        } else if (tab == SubmitterTab.SERVICE_REQUESTS) {
            page = submissions.findAllBySubmitterIdAndCategoryOrderByUpdatedAtDescIdAsc(
                    submitterId, SubmissionCategory.SERVICE_REQUEST, pageable
            );
        } else if (tab == SubmitterTab.DRAFTS) {
            page = submissions.findAllBySubmitterIdAndStageOrderByUpdatedAtDescIdAsc(
                    submitterId, SubmissionStage.DRAFT, pageable
            );
        } else if (tab == SubmitterTab.ACTION_REQUIRED) {
            page = submissions.findAllBySubmitterIdAndStageInOrderByUpdatedAtDescIdAsc(
                    submitterId, SubmitterSummaryService.ACTION_REQUIRED_STAGES, pageable
            );
        } else {
            page = submissions.findAllBySubmitterIdOrderByUpdatedAtDescIdAsc(submitterId, pageable);
        }
        Map<UUID, List<MissingItem>> openItems = openItemsBySubmission(page.getContent());
        return page.map(submission -> toSubmitterResponse(
                submission,
                openItems.getOrDefault(submission.getId(), List.of())
        ));
    }

    @Transactional(readOnly = true)
    public SubmitterSubmissionResponse forSubmitter(UUID id, String submitterId) {
        Submission submission = submissions.findByIdAndSubmitterId(id, submitterId)
                .orElseThrow(() -> new SubmissionNotFoundException(id));
        List<MissingItem> openItems = missingItems
                .findAllBySubmissionIdAndStatusOrderByRequestedAtAscIdAsc(id, MissingItemStatus.OPEN);
        return toSubmitterResponse(submission, openItems);
    }

    @Transactional
    public void deleteDraftForSubmitter(UUID id, String submitterId) {
        Submission submission = submissions.findByIdAndSubmitterIdForUpdate(id, submitterId)
                .orElseThrow(() -> new SubmissionNotFoundException(id));
        if (submission.getStage() != SubmissionStage.DRAFT) {
            throw new SubmissionConflictException("Only a draft submission can be deleted.");
        }

        uploadedDocuments.deleteFilesAfterCommit(documents.findAllBySubmissionIdOrderByCreatedAtAscIdAsc(id));
        auditTrail.record(
                submitterId,
                "submission.draft_deleted",
                id,
                AuditTrail.details("stage", SubmissionStage.DRAFT.name(), "title", submission.getTitle()),
                null
        );
        submissions.delete(submission);
    }

    private Map<UUID, List<MissingItem>> openItemsBySubmission(List<Submission> submissions) {
        if (submissions.isEmpty()) {
            return Map.of();
        }
        List<UUID> ids = submissions.stream().map(Submission::getId).toList();
        return missingItems
                .findAllBySubmissionIdInAndStatusOrderByRequestedAtAscIdAsc(ids, MissingItemStatus.OPEN)
                .stream()
                .collect(Collectors.groupingBy(MissingItem::getSubmissionId));
    }

    private static SubmitterSubmissionResponse toSubmitterResponse(
            Submission submission,
            List<MissingItem> openItems
    ) {
        Pending pending = pendingFor(submission, openItems);
        return SubmitterSubmissionResponse.from(
                submission,
                pending.action(),
                pending.href(),
                pending.message(),
                pending.since()
        );
    }

    private static Pending pendingFor(Submission submission, List<MissingItem> openItems) {
        if (!submitterCanAct(submission.getStage())) {
            return Pending.NONE;
        }
        if (!openItems.isEmpty()) {
            MissingItem next = openItems.stream()
                    .filter(item -> item.getKind() == MissingItemKind.DOCUMENT)
                    .findFirst()
                    .orElse(openItems.get(0));
            String label = next.getLabel().trim();
            String requestedMessage = clean(next.getMessage());
            String generatedMessage = openItems.size() == 1
                    ? "Reception needs: " + label + "."
                    : "Reception needs " + openItems.size() + " more items. Next: " + label + ".";
            String message = requestedMessage != null ? requestedMessage : generatedMessage;
            SubmitterPendingAction action = next.getKind() == MissingItemKind.DOCUMENT
                    ? SubmitterPendingAction.PROVIDE_DOCUMENT
                    : SubmitterPendingAction.PROVIDE_INFORMATION;
            Instant since = openItems.stream()
                    .map(MissingItem::getRequestedAt)
                    .min(Instant::compareTo)
                    .orElse(next.getRequestedAt());
            return new Pending(action, null, message, since);
        }
        String note = clean(submission.getInformationRequestedNote());
        if (note != null) {
            Instant since = submission.getInformationRequestedAt() == null
                    ? submission.getUpdatedAt()
                    : submission.getInformationRequestedAt();
            return new Pending(SubmitterPendingAction.PROVIDE_INFORMATION, null, note, since);
        }
        if (submission.getStage() == SubmissionStage.IMPROVEMENT_REQUESTED) {
            // The request may come from a lifecycle transition, which records its
            // guidance in the stage history rather than outcomeNote, so the action
            // must not depend on outcomeNote being present.
            String improvementNote = clean(submission.getOutcomeNote());
            String message = improvementNote != null
                    ? improvementNote
                    : "Reviewers requested an improved version. Open the case for the guidance.";
            Instant since = submission.getOutcomeDecidedAt() == null
                    ? submission.getUpdatedAt()
                    : submission.getOutcomeDecidedAt();
            return new Pending(
                    SubmitterPendingAction.PROVIDE_INFORMATION,
                    improvementHref(submission),
                    message,
                    since
            );
        }
        if (submission.getStage() == SubmissionStage.DRAFT) {
            return new Pending(
                    SubmitterPendingAction.CONTINUE_DRAFT,
                    null,
                    "Continue your draft and submit it.",
                    submission.getCreatedAt()
            );
        }
        return Pending.NONE;
    }

    private static String improvementHref(Submission submission) {
        return "/cases/" + submission.getId();
    }

    private static boolean submitterCanAct(SubmissionStage stage) {
        return canSubmitterUploadDocuments(stage);
    }

    static boolean canSubmitterUploadDocuments(SubmissionStage stage) {
        return stage == SubmissionStage.DRAFT
                || stage == SubmissionStage.SUBMITTED
                || stage == SubmissionStage.AWAITING_INFORMATION
                || stage == SubmissionStage.IMPROVEMENT_REQUESTED;
    }

    private record Pending(
            SubmitterPendingAction action,
            String href,
            String message,
            Instant since
    ) {
        private static final Pending NONE = new Pending(null, null, null, null);
    }

    @Transactional(readOnly = true)
    public CaseFileResponse caseFile(UUID id) {
        Submission submission = submissions.findById(id)
                .orElseThrow(() -> new SubmissionNotFoundException(id));
        return caseFile(submission);
    }

    @Transactional(readOnly = true)
    public SubmitterDraftResponse draftForSubmitter(UUID id, String submitterId) {
        Submission submission = submissions.findByIdAndSubmitterId(id, submitterId)
                .orElseThrow(() -> new SubmissionNotFoundException(id));
        if (submission.getStage() != SubmissionStage.DRAFT) {
            throw new SubmissionConflictException("Only a draft submission can be resumed.");
        }
        List<SubmissionDocument> storedDocuments = documents
                .findAllBySubmissionIdOrderByCreatedAtAscIdAsc(id);
        return SubmitterDraftResponse.from(submission, storedDocuments);
    }

    private CaseFileResponse caseFile(Submission submission) {
        UUID id = submission.getId();
        List<DocumentResponse> documentResponses = documents
                .findAllBySubmissionIdOrderByCreatedAtAscIdAsc(id)
                .stream()
                .map(DocumentResponse::from)
                .toList();
        List<CaseStageHistoryResponse> history = stageHistory
                .findAllBySubmissionIdOrderByChangedAtAsc(id)
                .stream()
                .map(CaseStageHistoryResponse::from)
                .toList();
        return new CaseFileResponse(SubmissionResponse.from(submission), documentResponses, history);
    }

    @Transactional(readOnly = true)
    public ReceptionQueueResponse receptionQueue(Pageable pageable) {
        Page<SubmissionResponse> page = submissions
                .findAllByStageOrderBySubmittedAtDescIdAsc(SubmissionStage.SUBMITTED, pageable)
                .map(SubmissionResponse::from);
        PipelineMetricsRepository.QueueCounts counts = metrics.receptionQueue(
                clock.instant().minus(Duration.ofDays(14))
        );
        return new ReceptionQueueResponse(
                page.getContent(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages(),
                counts.inQueue(),
                counts.awaitingAction(),
                counts.recentlyUpdated()
        );
    }

    /**
     * Briefs waiting on the submitter after reception asked for more
     * information, with an overdue flag and the last reminder timestamp.
     */
    @Transactional(readOnly = true)
    public MissingDocsQueueResponse missingDocsQueue(Pageable pageable) {
        Page<Submission> page = submissions.findAllWithOpenItemsByStage(
                SubmissionStage.AWAITING_INFORMATION,
                pageable
        );
        List<UUID> ids = page.getContent().stream().map(Submission::getId).toList();
        Map<UUID, List<MissingItem>> openItems = ids.isEmpty()
                ? Map.of()
                : missingItems
                        .findAllBySubmissionIdInAndStatusOrderByRequestedAtAscIdAsc(
                                ids,
                                MissingItemStatus.OPEN
                        )
                        .stream()
                        .collect(Collectors.groupingBy(MissingItem::getSubmissionId));
        Instant now = clock.instant();
        List<MissingDocsQueueItem> items = page.getContent().stream()
                .map(submission -> {
                    List<MissingItem> own = openItems.getOrDefault(submission.getId(), List.of());
                    Instant dueAt = own.stream()
                            .map(MissingItem::getDueAt)
                            .filter(Objects::nonNull)
                            .min(Instant::compareTo)
                            .orElse(null);
                    Instant lastRemindedAt = own.stream()
                            .map(MissingItem::getLastRemindedAt)
                            .filter(Objects::nonNull)
                            .max(Instant::compareTo)
                            .orElse(null);
                    boolean overdue = dueAt != null && dueAt.isBefore(now);
                    return new MissingDocsQueueItem(
                            submission.getId(),
                            submission.getCode(),
                            submission.getTitle(),
                            submission.getCategory(),
                            submission.getSubmitterName() == null
                                    ? submission.getSubmitterEmail()
                                    : submission.getSubmitterName(),
                            submission.getSubmitterEmail(),
                            submission.getSubmittedAt(),
                            dueAt,
                            lastRemindedAt,
                            overdue,
                            own.stream().map(MissingItemResponse::from).toList()
                    );
                })
                .toList();
        long overdueCount = missingItems.countOverdueSubmissions(
                SubmissionStage.AWAITING_INFORMATION,
                MissingItemStatus.OPEN,
                now
        );
        return new MissingDocsQueueResponse(
                items,
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages(),
                overdueCount
        );
    }

    private void applyIntakeDetails(Submission submission, CreateSubmissionRequest request) {
        String department = clean(request.department());
        if (submission.getCategory() == SubmissionCategory.SERVICE_REQUEST && department == null) {
            department = suggestDepartment(clean(request.serviceRequested()));
        } else if (submission.getCategory() != SubmissionCategory.SERVICE_REQUEST
                && department == null) {
            department = DEFAULT_DEPARTMENT;
        }
        submission.applyIntakeDetails(
                clean(request.submitterPhone()),
                clean(request.serviceRequested()),
                request.serviceRequester(),
                department,
                clean(request.expectedResult()),
                request.preferredAt(),
                clean(request.acceptedRulesVersion())
        );
    }

    private void applyIntakeDetails(Submission submission, DraftSubmissionRequest request) {
        String department = clean(request.department());
        if (submission.getCategory() == SubmissionCategory.SERVICE_REQUEST && department == null) {
            department = suggestDepartment(clean(request.serviceRequested()));
        } else if (submission.getCategory() != SubmissionCategory.SERVICE_REQUEST
                && department == null) {
            department = DEFAULT_DEPARTMENT;
        }
        submission.applyIntakeDetails(
                clean(request.submitterPhone()),
                clean(request.serviceRequested()),
                request.serviceRequester(),
                department,
                clean(request.expectedResult()),
                request.preferredAt(),
                clean(request.acceptedRulesVersion())
        );
    }

    private String suggestDepartment(String serviceRequested) {
        if (serviceRequested == null) {
            return null;
        }
        String normalized = serviceRequested.toLowerCase(Locale.ROOT);
        return sectorsCatalog.activeSectors().stream()
                .map(SectorResponse::name)
                .filter(name -> name != null && !name.isBlank())
                .filter(name -> normalized.contains(name.toLowerCase(Locale.ROOT))
                        || name.toLowerCase(Locale.ROOT).contains(normalized))
                .findFirst()
                .orElse(null);
    }

    private void notifySubmitter(
            Submission submission,
            String eventType,
            String subject,
            String message,
            String actor,
            Instant occurredAt
    ) {
        String recipient = isEmailAddress(submission.getSubmitterEmail())
                ? submission.getSubmitterEmail()
                : emailFromSubmitterId(submission.getSubmitterId());
        if (recipient == null) {
            return;
        }
        notificationOutbox.recordSubmitterNotification(
                submission.getId(),
                eventType,
                submission.getCode(),
                recipient,
                subject,
                message,
                actor,
                occurredAt
        );
    }

    /**
     * Records the reception-facing intake notification. Delivery is skipped when
     * the reception mailbox is not configured, so local and test environments do
     * not accumulate undeliverable outbox rows.
     */
    private void notifyReception(
            Submission submission,
            String eventType,
            String subject,
            String message,
            String actor,
            Instant occurredAt
    ) {
        if (!isEmailAddress(receptionEmail)) {
            return;
        }
        notificationOutbox.recordSubmitterNotification(
                submission.getId(),
                eventType,
                submission.getCode(),
                receptionEmail.trim(),
                subject,
                message,
                actor,
                occurredAt
        );
    }

    private void resolveOpenInformationItems(UUID submissionId, String actor, Instant now) {
        List<MissingItem> openItems = missingItems
                .findAllBySubmissionIdAndKindAndStatusOrderByRequestedAtAscIdAsc(
                        submissionId,
                        MissingItemKind.INFORMATION,
                        MissingItemStatus.OPEN
                );
        if (openItems.isEmpty()) {
            return;
        }
        for (MissingItem item : openItems) {
            item.resolve(actor, "Submitter replied with the requested information.", now);
        }
        missingItems.saveAll(openItems);
    }

    private void resolveOpenDocumentItems(
            UUID submissionId,
            DocumentType documentType,
            String documentName,
            String actor,
            Instant now
    ) {
        List<MissingItem> openItems = missingItems
                .findAllBySubmissionIdAndKindAndDocumentTypeAndStatus(
                        submissionId,
                        MissingItemKind.DOCUMENT,
                        documentType,
                        MissingItemStatus.OPEN
                );
        if (openItems.isEmpty()) {
            return;
        }
        for (MissingItem item : openItems) {
            item.resolve(actor, "Document provided: " + documentName, now);
        }
        missingItems.saveAll(openItems);
    }

    private static MissingItem createMissingItem(
            UUID submissionId,
            MissingItemRequest item,
            String actor,
            Instant now
    ) {
        if (item.label() == null || item.label().isBlank()) {
            throw new InvalidSubmissionException("A label is required for every missing item.");
        }
        String label = item.label().trim();
        String note = clean(item.note());
        String reason = clean(item.reason());
        String message = clean(item.message());
        return item.documentType() == null
                ? MissingItem.information(
                        UUID.randomUUID(),
                        submissionId,
                        label,
                        note,
                        reason,
                        item.dueAt(),
                        message,
                        actor,
                        now
                )
                : MissingItem.document(
                        UUID.randomUUID(),
                        submissionId,
                        label,
                        note,
                        reason,
                        item.dueAt(),
                        message,
                        item.documentType(),
                        actor,
                        now
                );
    }

    private static void requireCategoryDetails(CreateSubmissionRequest request) {
        boolean studentDetails = hasStudentDetails(request);
        boolean serviceDetails = hasServiceDetails(request);
        if (request.category() == SubmissionCategory.STUDENT) {
            if (serviceDetails) {
                throw new InvalidSubmissionException(
                        "Service-request details may only be provided for service requests."
                );
            }
            return;
        }
        if (studentDetails) {
            throw new InvalidSubmissionException(
                    "Student-specific details may only be provided for student submissions."
            );
        }
        if (request.category() == SubmissionCategory.GENERAL && serviceDetails) {
            throw new InvalidSubmissionException(
                    "Service-request details may only be provided for service requests."
            );
        }
    }

    private static boolean hasStudentDetails(CreateSubmissionRequest request) {
        return clean(request.studentNumber()) != null
                || clean(request.programme()) != null
                || clean(request.supervisor()) != null
                || request.recommendationLetterStatus() != null;
    }

    private static boolean hasServiceDetails(CreateSubmissionRequest request) {
        String department = clean(request.department());
        return clean(request.serviceRequested()) != null
                || request.serviceRequester() != null
                || (department != null && !DEFAULT_DEPARTMENT.equalsIgnoreCase(department))
                || clean(request.expectedResult()) != null;
    }

    /**
     * A draft may be partial but must never mix fields from two categories: the
     * submission table enforces the same rule once the draft is stored.
     */
    private static void requireDraftCategoryDetails(
            SubmissionCategory category,
            String studentNumber,
            String programme,
            String supervisor,
            RecommendationLetterStatus recommendationLetterStatus,
            String serviceRequested,
            ServiceRequester serviceRequester,
            String department,
            String expectedResult
    ) {
        boolean studentDetails = clean(studentNumber) != null
                || clean(programme) != null
                || clean(supervisor) != null
                || recommendationLetterStatus != null;
        String cleanDepartment = clean(department);
        boolean serviceDetails = clean(serviceRequested) != null
                || serviceRequester != null
                || (cleanDepartment != null && !DEFAULT_DEPARTMENT.equalsIgnoreCase(cleanDepartment))
                || clean(expectedResult) != null;
        if (category == SubmissionCategory.STUDENT && serviceDetails) {
            throw new InvalidSubmissionException(
                    "Service-request details may only be provided for service requests."
            );
        }
        if (category != SubmissionCategory.STUDENT && studentDetails) {
            throw new InvalidSubmissionException(
                    "Student-specific details may only be provided for student submissions."
            );
        }
        if (category != SubmissionCategory.SERVICE_REQUEST && serviceDetails) {
            throw new InvalidSubmissionException(
                    "Service-request details may only be provided for service requests."
            );
        }
    }

    /**
     * A draft may be edited by its submitter and by the staff member who
     * registered it. Anyone else cannot see the draft, so this also keeps the
     * edit endpoint aligned with the case-file capabilities.
     */
    private static void requireDraftOwner(Submission submission, String actor) {
        if (!submission.getSubmitterId().equals(actor)
                && !actor.equals(submission.getRegisteredBy())) {
            throw new AccessDeniedException("Only the submitter or the staff member who registered the brief can edit it.");
        }
    }

    static void requireSubmitterOwnership(Submission submission, String actor, boolean submitter) {
        if (submitter && !submission.getSubmitterId().equals(actor)) {
            throw new AccessDeniedException("Submitters may only modify their own submissions.");
        }
    }

    private static void requireSubmitterReplyOwnership(Submission submission, String actor) {
        if (!submission.getSubmitterId().equals(actor)) {
            throw new AccessDeniedException("Submitters may only reply to their own submissions.");
        }
        if (submission.getStage() != SubmissionStage.AWAITING_INFORMATION
                && submission.getStage() != SubmissionStage.SUBMITTED
                && submission.getStage() != SubmissionStage.IMPROVEMENT_REQUESTED) {
            throw new SubmissionConflictException(
                    "Only a submitted, awaiting-information or improvement-requested submission can be replied to."
            );
        }
    }

    private static void requireSubmitterDocumentOwnership(
            Submission submission,
            String actor,
            boolean submitter
    ) {
        if (!submitter) {
            return;
        }
        if (!submission.getSubmitterId().equals(actor)) {
            throw new AccessDeniedException("Submitters may only attach documents to their own submissions.");
        }
        if (!canSubmitterUploadDocuments(submission.getStage())) {
            throw new AccessDeniedException(
                    "Submitters may attach documents only while the brief can still change, before forwarding or while an improvement request is open."
            );
        }
    }

    private static String emailFromSubmitterId(String submitterId) {
        return isEmailAddress(submitterId) ? submitterId : null;
    }

    private static void requireValidSubmitterEmail(String email) {
        String cleaned = clean(email);
        if (cleaned != null && !isEmailAddress(cleaned)) {
            throw new InvalidSubmissionException("The submitter email address is invalid.");
        }
    }

    static boolean isEmailAddress(String email) {
        if (email == null || email.isBlank()) {
            return false;
        }
        try {
            InternetAddress address = new InternetAddress(email);
            address.validate();
            return email.equals(address.getAddress());
        } catch (AddressException exception) {
            return false;
        }
    }

    private static void requireSubmitterRecommendationStatus(
            CreateSubmissionRequest request,
            boolean submitter
    ) {
        if (submitter && request.recommendationLetterStatus() == RecommendationLetterStatus.VERIFIED) {
            throw new AccessDeniedException("Submitters cannot mark a recommendation letter as verified.");
        }
    }

    private static void requireSubmitterRecommendationStatus(RecommendationLetterStatus status) {
        if (status == RecommendationLetterStatus.VERIFIED) {
            throw new AccessDeniedException("Submitters cannot mark a recommendation letter as verified.");
        }
    }

    private void requireManualProjectCode(String projectCode) {
        if (projectCode.matches("PRJ-\\d{4}-\\d{6}")) {
            throw new InvalidSubmissionException(
                    "Project codes in the PRJ-YYYY-NNNNNN format are allocated automatically; "
                            + "leave the code blank or supply a different reference."
            );
        }
        if (submissions.existsByProjectCode(projectCode)) {
            throw new SubmissionConflictException("The project code is already in use.");
        }
    }

    static void requireSubmitterDocumentStatus(DocumentStatus status, boolean submitter) {
        if (submitter && status != DocumentStatus.SUBMITTED) {
            throw new AccessDeniedException("Submitters may only mark documents as submitted.");
        }
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String valueOrEmpty(String value) {
        return value == null ? "" : value.trim();
    }

    static int caseYear(Instant receivedAt) {
        return receivedAt.atZone(CASE_CODE_ZONE).getYear();
    }
}
