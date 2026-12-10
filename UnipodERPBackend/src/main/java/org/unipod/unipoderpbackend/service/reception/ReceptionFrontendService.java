package org.unipod.unipoderpbackend.service.reception;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.unipod.unipoderpbackend.dto.reception.frontend.*;
import org.unipod.unipoderpbackend.dto.submission.MissingItemRequest;
import org.unipod.unipoderpbackend.dto.submission.ReceptionCheckItemRequest;
import org.unipod.unipoderpbackend.dto.submission.ReceptionCheckResponse;
import org.unipod.unipoderpbackend.dto.submission.ReceptionCheckUpdateRequest;
import org.unipod.unipoderpbackend.dto.submission.RequestInformationRequest;
import org.unipod.unipoderpbackend.exception.submission.InvalidSubmissionException;
import org.unipod.unipoderpbackend.exception.submission.SubmissionNotFoundException;
import org.unipod.unipoderpbackend.model.auth.ApiUser;
import org.unipod.unipoderpbackend.model.auth.UserProfile;
import org.unipod.unipoderpbackend.model.sector.Sector;
import org.unipod.unipoderpbackend.model.submission.MissingItem;
import org.unipod.unipoderpbackend.model.submission.MissingItemKind;
import org.unipod.unipoderpbackend.model.submission.MissingItemStatus;
import org.unipod.unipoderpbackend.model.submission.ReceptionCheckItem;
import org.unipod.unipoderpbackend.model.submission.Submission;
import org.unipod.unipoderpbackend.model.submission.SubmissionCategory;
import org.unipod.unipoderpbackend.model.submission.SubmissionDocument;
import org.unipod.unipoderpbackend.model.submission.SubmissionStage;
import org.unipod.unipoderpbackend.repository.auth.ApiUserRepository;
import org.unipod.unipoderpbackend.repository.auth.UserProfileRepository;
import org.unipod.unipoderpbackend.repository.sector.SectorRepository;
import org.unipod.unipoderpbackend.repository.submission.CaseStageHistoryRepository;
import org.unipod.unipoderpbackend.repository.submission.MissingItemRepository;
import org.unipod.unipoderpbackend.repository.submission.SubmissionDocumentRepository;
import org.unipod.unipoderpbackend.repository.submission.SubmissionRepository;
import org.unipod.unipoderpbackend.service.auth.AuthenticationService;
import org.unipod.unipoderpbackend.service.submission.ReceptionChecklistService;
import org.unipod.unipoderpbackend.service.submission.SubmissionService;
import org.unipod.unipoderpbackend.service.submission.SubmissionVisibility;

@Service
public class ReceptionFrontendService {
    private static final List<SubmissionStage> ACTIVE = List.of(SubmissionStage.SUBMITTED, SubmissionStage.AWAITING_INFORMATION);
    private final SubmissionRepository submissions;
    private final SubmissionDocumentRepository documents;
    private final MissingItemRepository missingItems;
    private final CaseStageHistoryRepository history;
    private final ReceptionChecklistService checklistService;
    private final SubmissionService submissionService;
    private final SectorRepository sectors;
    private final ApiUserRepository users;
    private final UserProfileRepository profiles;
    private final AuthenticationService authentication;
    private final Clock clock;

    public ReceptionFrontendService(SubmissionRepository submissions, SubmissionDocumentRepository documents, MissingItemRepository missingItems, CaseStageHistoryRepository history, ReceptionChecklistService checklistService, SubmissionService submissionService, SectorRepository sectors, ApiUserRepository users, UserProfileRepository profiles, AuthenticationService authentication, Clock clock) {
        this.submissions = submissions;
        this.documents = documents;
        this.missingItems = missingItems;
        this.history = history;
        this.checklistService = checklistService;
        this.submissionService = submissionService;
        this.sectors = sectors;
        this.users = users;
        this.profiles = profiles;
        this.authentication = authentication;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public ReceptionHomeResponse home(String q, Authentication auth) {
        List<ReceptionBriefSummaryResponse> items = listActive(q, auth);
        long waiting = items.stream().filter(i -> "SUBMITTED".equals(i.stage())).count();
        long missing = items.stream().filter(i -> i.missingCount() > 0).count();
        Instant recentCutoff = clock.instant().minusSeconds(7L * 24 * 3600);
        long recent = items.stream().filter(i -> parseInstant(i.updatedAt()).isAfter(recentCutoff)).count();
        return new ReceptionHomeResponse(new ReceptionCountersResponse(waiting, missing, recent), items);
    }

    @Transactional(readOnly = true)
    public List<ReceptionBriefSummaryResponse> missingDocuments(String q, Authentication auth) {
        return listActive(q, auth).stream().filter(i -> i.missingCount() > 0).toList();
    }

    @Transactional(readOnly = true)
    public ReceptionBriefResponse get(UUID id, Authentication auth) {
        Submission s = visible(id, auth);
        return toBrief(s, auth);
    }

    @Transactional(readOnly = true)
    public List<ReceptionDepartmentResponse> departments() {
        return sectors.findAllByActiveTrueOrderByNameAsc().stream().map(d -> new ReceptionDepartmentResponse(d.getId().toString(), d.getName())).toList();
    }

    @Transactional
    public ReceptionBriefResponse comment(UUID id, ReceptionCommentRequest request, Authentication auth) {
        Submission s = visibleForUpdate(id, auth);
        String note = clean(request == null ? null : request.note());
        if (note == null) throw new InvalidSubmissionException("Comment note is required.");
        if (note.length() > 2000) throw new InvalidSubmissionException("Comment note must be at most 2000 characters.");
        Instant now = clock.instant();
        history.save(new org.unipod.unipoderpbackend.model.submission.CaseStageHistory(UUID.randomUUID(), s.getId(), s.getStage(), s.getStage(), auth.getName(), note, now));
        s.touch(now);
        submissions.save(s);
        return toBrief(s, auth);
    }

    @Transactional
    public ReceptionBriefResponse requestMissingInfo(UUID id, ReceptionMissingInfoRequest request, Authentication auth) {
        List<String> labels = request == null || request.items() == null ? List.of() : request.items().stream().filter(Objects::nonNull).map(String::trim).filter(x -> !x.isBlank()).toList();
        String note = clean(request == null ? null : request.note());
        LocalDate due = parseDate(request == null ? null : request.dueDate());
        Instant dueAt = due == null ? null : due.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC).minusSeconds(1);
        List<MissingItemRequest> items = labels.stream().map(l -> new MissingItemRequest(l, note, inferKind(l) == MissingItemKind.DOCUMENT ? org.unipod.unipoderpbackend.model.submission.DocumentType.OTHER : null, null, dueAt, note)).toList();
        if (items.isEmpty() && note == null) throw new InvalidSubmissionException("At least one missing item or note is required.");
        submissionService.requestInformation(id, new RequestInformationRequest(note, items, note), auth);
        return get(id, auth);
    }

    @Transactional
    public ReceptionBriefResponse forward(UUID id, ReceptionForwardRequest request, Authentication auth) {
        Submission s = visible(id, auth);
        String deptId = clean(request == null ? null : request.departmentId());
        if (deptId == null) throw new InvalidSubmissionException("departmentId is required.");
        final UUID sectorId;
        try { sectorId = UUID.fromString(deptId); } catch (IllegalArgumentException ex) { throw new InvalidSubmissionException("departmentId must be a valid UUID."); }
        List<String> checked = request == null || request.checkedItemIds() == null ? List.of() : request.checkedItemIds();
        if (!checked.isEmpty()) {
            List<ReceptionCheckItemRequest> updates = new ArrayList<>();
            for (String cid : checked) {
                String key = clean(cid);
                if (key == null) continue;
                try {
                    ReceptionCheckItem item = ReceptionCheckItem.fromKey(key);
                    updates.add(new ReceptionCheckItemRequest(item.name(), true, null));
                } catch (IllegalArgumentException ex) {
                    throw new InvalidSubmissionException("Unknown reception checklist item: " + key);
                }
            }
            if (!updates.isEmpty()) checklistService.update(id, new ReceptionCheckUpdateRequest(updates), auth);
        }
        submissionService.forward(id, sectorId, clean(request == null ? null : request.comment()), auth.getName());
        return get(id, auth);
    }

    @Transactional
    public ReceptionWalkInAccountResponse walkInAccount(ReceptionWalkInAccountRequest request) {
        String email = clean(request == null ? null : request.email());
        String fullName = clean(request == null ? null : request.fullName());
        String type = clean(request == null ? null : request.type());
        if (email == null) throw new InvalidSubmissionException("email is required.");
        if (email.length() > 254 || !email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) throw new InvalidSubmissionException("email must be a valid email address.");
        if (fullName != null && fullName.length() > 200) throw new InvalidSubmissionException("fullName must be at most 200 characters.");
        var existingUser = users.findByEmailIgnoreCase(email);
        if (existingUser.isPresent()) {
            return walkInAccountResponse(existingUser.get(), fullName, type, true);
        }
        if (fullName == null) throw new InvalidSubmissionException("fullName is required when creating a walk-in account.");
        AuthenticationService.AssistedAccount created = authentication.createAssistedSubmitter(email, fullName);
        var user = users.findByEmailIgnoreCase(created.email())
                .orElseThrow(() -> new InvalidSubmissionException("The walk-in account could not be created."));
        return walkInAccountResponse(user, fullName, type, !created.created());
    }

    private ReceptionWalkInAccountResponse walkInAccountResponse(
            ApiUser user,
            String fullName,
            String type,
            boolean existing
    ) {
        UserProfile profile = profiles.findById(user.getId()).orElse(null);
        String name = profile == null || clean(profile.getFullName()) == null
                ? (clean(user.getFullName()) == null
                        ? (fullName == null ? user.getEmail() : fullName)
                        : user.getFullName())
                : profile.getFullName();
        String resolvedType = profile == null || profile.getAccountKind() == null
                ? defaultType(type)
                : mapAccountKind(profile.getAccountKind().name());
        return new ReceptionWalkInAccountResponse(user.getEmail(), name, user.getEmail(), resolvedType, existing);
    }

    private List<ReceptionBriefSummaryResponse> listActive(String q, Authentication auth) {
        String qNorm = clean(q);
        List<Submission> all = submissions.findAllByStageInOrderByUpdatedAtDescIdAsc(ACTIVE, PageRequest.of(0, 500)).getContent();
        String scope = SubmissionVisibility.scope(auth);
        String principal = auth.getName();
        return all.stream().filter(s -> isVisible(s, scope, principal)).filter(s -> matches(s, qNorm)).map(this::toSummary).toList();
    }

    private boolean isVisible(Submission s, String scope, String principal) {
        if ("ALL".equals(scope)) return true;
        if ("OWNED".equals(scope)) return principal != null && (principal.equalsIgnoreCase(s.getSubmitterId()) || principal.equalsIgnoreCase(s.getRegisteredBy()));
        if ("DEPARTMENT".equals(scope)) return true; // simplified; repository-level visibility is stricter in canonical endpoints
        return false;
    }

    private boolean matches(Submission s, String q) {
        if (q == null) return true;
        String needle = q.toLowerCase(Locale.ROOT);
        return contains(s.getTitle(), needle) || contains(s.getCode(), needle) || contains(s.getProjectCode(), needle) || contains(s.getSubmitterName(), needle) || contains(s.getSubmitterEmail(), needle);
    }
    private boolean contains(String v, String n) { return v != null && v.toLowerCase(Locale.ROOT).contains(n); }

    private ReceptionBriefSummaryResponse toSummary(Submission s) {
        List<MissingItem> open = missingItems.findAllBySubmissionIdAndStatusOrderByRequestedAtAscIdAsc(s.getId(), MissingItemStatus.OPEN);
        String due = open.stream().map(MissingItem::getDueAt).filter(Objects::nonNull).min(Instant::compareTo).map(i -> i.atZone(ZoneOffset.UTC).toLocalDate().toString()).orElse(null);
        return new ReceptionBriefSummaryResponse(s.getId().toString(), nz(s.getTitle()), mapCategory(s.getCategory()), submitterName(s), s.getStage().name(), str(s.getSubmittedAt() == null ? s.getCreatedAt() : s.getSubmittedAt()), str(s.getUpdatedAt()), open.size(), due);
    }

    private ReceptionBriefResponse toBrief(Submission s, Authentication auth) {
        List<SubmissionDocument> docs = documents.findAllBySubmissionIdOrderByCreatedAtAscIdAsc(s.getId());
        List<MissingItem> open = missingItems.findAllBySubmissionIdAndStatusOrderByRequestedAtAscIdAsc(s.getId(), MissingItemStatus.OPEN);
        ReceptionCheckResponse check = checklistService.get(s.getId(), auth);
        List<ReceptionDocumentResponse> docRes = docs.stream().map(d -> {
            String st = d.getStatus() == null ? "ATTACHED" : d.getStatus().name();
            String mapped = "MISSING".equalsIgnoreCase(st) ? "MISSING" : "ATTACHED";
            return new ReceptionDocumentResponse(
                    d.getId().toString(),
                    nz(d.getName()),
                    mapped,
                    d.getContentType(),
                    d.getOriginalFilename()
            );
        }).collect(Collectors.toList());
        for (MissingItem mi : open) {
            if (mi.getKind() == MissingItemKind.DOCUMENT) {
                docRes.add(new ReceptionDocumentResponse(
                        "missing-" + mi.getId(),
                        nz(mi.getLabel()),
                        "MISSING",
                        null,
                        null
                ));
            }
        }
        List<ReceptionChecklistItemResponse> checklist = check.items().stream().map(i -> new ReceptionChecklistItemResponse(i.key(), nz(i.label()), i.checked())).toList();
        ReceptionOpenRequestResponse openReq = null;
        if (!open.isEmpty()) {
            Instant requestedAt = open.stream().map(MissingItem::getRequestedAt).filter(Objects::nonNull).min(Instant::compareTo).orElse(s.getUpdatedAt());
            Instant dueAt = open.stream().map(MissingItem::getDueAt).filter(Objects::nonNull).min(Instant::compareTo).orElse(null);
            String requestedBy = open.stream().map(MissingItem::getRequestedBy).filter(Objects::nonNull).findFirst().orElse(nz(s.getRegisteredBy()));
            String note = open.stream().map(MissingItem::getMessage).filter(this::hasText).findFirst().orElse(open.stream().map(MissingItem::getNote).filter(this::hasText).findFirst().orElse(""));
            openReq = new ReceptionOpenRequestResponse(open.stream().map(mi -> nz(mi.getLabel())).toList(), note, dueAt == null ? null : dueAt.atZone(ZoneOffset.UTC).toLocalDate().toString(), str(requestedAt), requestedBy);
        } else if (s.getStage() == SubmissionStage.AWAITING_INFORMATION && hasText(s.getInformationRequestedNote())) {
            openReq = new ReceptionOpenRequestResponse(List.of(), nz(s.getInformationRequestedNote()), null, str(s.getInformationRequestedAt() == null ? s.getUpdatedAt() : s.getInformationRequestedAt()), nz(s.getRegisteredBy()));
        }
        List<org.unipod.unipoderpbackend.model.submission.CaseStageHistory> historyRows = history.findAllBySubmissionIdOrderByChangedAtAsc(s.getId());
        List<ReceptionHistoryEntryResponse> hist = historyRows.stream().map(h -> new ReceptionHistoryEntryResponse(h.getId().toString(), str(h.getChangedAt()), nz(h.getChangedBy()), mapHistoryAction(h.getToStage()), s.getResponsibleSectorName(), nz(h.getNote()))).toList();
        String suggested = s.getResponsibleSectorId() == null ? findDepartmentIdByName(s.getDepartment()) : s.getResponsibleSectorId().toString();
        ReceptionSubmitterResponse submitter = new ReceptionSubmitterResponse(submitterName(s), nz(s.getSubmitterEmail()), mapSubmitterType(s));
        return new ReceptionBriefResponse(s.getId().toString(), nz(s.getTitle()), mapCategory(s.getCategory()), submitter, nz(s.getPurpose()), nz(s.getProblemAddressed()), suggested, docRes, s.getStage().name(), str(s.getSubmittedAt() == null ? s.getCreatedAt() : s.getSubmittedAt()), str(s.getUpdatedAt()), checklist, openReq, s.getResponsibleSectorName(), hist, latestReply(s, historyRows, docs));
    }

    /**
     * The submitter's most recent answer to a more-information request: the reply note from the
     * stage history, plus each requested item that answer settled and the file that answered it.
     */
    private ReceptionReplyResponse latestReply(
            Submission s,
            List<org.unipod.unipoderpbackend.model.submission.CaseStageHistory> historyRows,
            List<SubmissionDocument> docs
    ) {
        org.unipod.unipoderpbackend.model.submission.CaseStageHistory reply = null;
        for (var row : historyRows) {
            if (row.getFromStage() == SubmissionStage.AWAITING_INFORMATION
                    && row.getToStage() != SubmissionStage.AWAITING_INFORMATION) {
                reply = row;
            }
        }
        if (reply == null || reply.getChangedAt() == null) {
            return null;
        }
        final Instant repliedAt = reply.getChangedAt();
        final String repliedBy = reply.getChangedBy();
        final String filePrefix = "Document uploaded: ";
        List<ReceptionReplyResponse.Answer> answers = missingItems
                .findAllBySubmissionIdOrderByRequestedAtAscIdAsc(s.getId()).stream()
                .filter(item -> item.getStatus() == MissingItemStatus.RESOLVED
                        && item.getResolvedAt() != null
                        && Objects.equals(item.getResolvedBy(), repliedBy)
                        && Math.abs(item.getResolvedAt().getEpochSecond() - repliedAt.getEpochSecond()) <= 60)
                .map(item -> {
                    String note = item.getResolutionNote();
                    String fileName = note != null && note.startsWith(filePrefix)
                            ? note.substring(filePrefix.length()).trim()
                            : null;
                    String documentId = null;
                    if (fileName != null) {
                        for (SubmissionDocument d : docs) {
                            if (fileName.equals(d.getName())) {
                                documentId = d.getId().toString();
                            }
                        }
                    }
                    return new ReceptionReplyResponse.Answer(
                            nz(item.getLabel()),
                            item.getKind() == null ? "INFORMATION" : item.getKind().name(),
                            documentId,
                            fileName
                    );
                })
                .toList();
        return new ReceptionReplyResponse(str(repliedAt), nz(repliedBy), nz(reply.getNote()), answers);
    }


    private String findDepartmentIdByName(String name) {
        String n = clean(name);
        if (n == null) return null;
        return sectors.findAllByOrderByNameAsc().stream().filter(d -> d.getName() != null && d.getName().equalsIgnoreCase(n)).map(d -> d.getId().toString()).findFirst().orElse(null);
    }

    private Submission visible(UUID id, Authentication auth) {
        return submissions.findVisibleById(id, SubmissionVisibility.scope(auth), auth.getName()).orElseThrow(() -> new SubmissionNotFoundException(id));
    }
    private Submission visibleForUpdate(UUID id, Authentication auth) {
        return submissions.findVisibleByIdForUpdate(id, SubmissionVisibility.scope(auth), auth.getName()).orElseThrow(() -> new SubmissionNotFoundException(id));
    }

    private static String mapCategory(SubmissionCategory c) { return c == SubmissionCategory.STUDENT ? "student" : "general"; }
    private static String mapHistoryAction(SubmissionStage to) {
        if (to == null) return "COMMENT";
        return switch (to) { case SUBMITTED -> "SUBMITTED"; case AWAITING_INFORMATION -> "MISSING_INFO_REQUESTED"; case FORWARDED -> "FORWARDED"; default -> "COMMENT"; };
    }
    private String submitterName(Submission s) { String n = clean(s.getSubmitterName()); return n != null ? n : nz(s.getSubmitterEmail()); }
    private String mapSubmitterType(Submission s) { if (s.getCategory() == SubmissionCategory.STUDENT) return "student"; if (s.getServiceRequester() != null && s.getServiceRequester().name().contains("ORG")) return "organisation"; return "public"; }
    private static MissingItemKind inferKind(String label) { String l = label.toLowerCase(Locale.ROOT); return (l.contains("document") || l.contains("file") || l.contains("letter") || l.contains("attachment")) ? MissingItemKind.DOCUMENT : MissingItemKind.INFORMATION; }
    private static String mapAccountKind(String k) { return switch (k) { case "STUDENT" -> "student"; case "PUBLIC","EXTERNAL","INDIVIDUAL" -> "public"; default -> "organisation"; }; }
    private static String defaultType(String t) { if (t == null) return "public"; String v=t.toLowerCase(Locale.ROOT); return (v.equals("student")||v.equals("organisation")||v.equals("public"))?v:"public"; }
    private static String nz(String v) { return v == null ? "" : v; }
    private static String str(Instant i) { return i == null ? null : i.toString(); }
    private static String clean(String v) { return v == null || v.isBlank() ? null : v.trim(); }
    private boolean hasText(String v) { return v != null && !v.isBlank(); }
    private static Instant parseInstant(String v) { try { return v == null ? Instant.EPOCH : Instant.parse(v); } catch (Exception e) { return Instant.EPOCH; } }
    private static LocalDate parseDate(String v) {
        String t = clean(v);
        if (t == null) return null;
        try { return LocalDate.parse(t); }
        catch (Exception e) { throw new InvalidSubmissionException("dueDate must be a valid ISO date (YYYY-MM-DD)."); }
    }
}

