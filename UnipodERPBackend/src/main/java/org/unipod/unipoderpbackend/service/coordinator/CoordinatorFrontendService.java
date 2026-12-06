package org.unipod.unipoderpbackend.service.coordinator;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.unipod.unipoderpbackend.dto.coordinator.CoordinatorDtos.*;
import org.unipod.unipoderpbackend.dto.review.AssignReviewerRequest;
import org.unipod.unipoderpbackend.dto.review.SaveReviewSettingsRequest;
import org.unipod.unipoderpbackend.dto.submission.ConfirmProjectRequest;
import org.unipod.unipoderpbackend.dto.submission.RejectSubmissionRequest;
import org.unipod.unipoderpbackend.exception.submission.InvalidSubmissionException;
import org.unipod.unipoderpbackend.exception.submission.SubmissionNotFoundException;
import org.unipod.unipoderpbackend.model.auth.ApiUser;
import org.unipod.unipoderpbackend.model.auth.ApiUserRole;
import org.unipod.unipoderpbackend.model.improvement.RefinementRequest;
import org.unipod.unipoderpbackend.model.improvement.RefinementSource;
import org.unipod.unipoderpbackend.model.improvement.RefinementStatus;
import org.unipod.unipoderpbackend.model.review.Review;
import org.unipod.unipoderpbackend.model.review.ReviewAssignment;
import org.unipod.unipoderpbackend.model.review.ReviewMode;
import org.unipod.unipoderpbackend.model.review.ReviewSettings;
import org.unipod.unipoderpbackend.model.submission.Submission;
import org.unipod.unipoderpbackend.model.submission.SubmissionCategory;
import org.unipod.unipoderpbackend.model.submission.SubmissionStage;
import org.unipod.unipoderpbackend.repository.auth.ApiUserRepository;
import org.unipod.unipoderpbackend.repository.improvement.CaseRevisionRepository;
import org.unipod.unipoderpbackend.repository.improvement.RefinementRequestRepository;
import org.unipod.unipoderpbackend.repository.improvement.RefinementRequestedChangeRepository;
import org.unipod.unipoderpbackend.repository.review.ReviewAssignmentRepository;
import org.unipod.unipoderpbackend.repository.review.ReviewRepository;
import org.unipod.unipoderpbackend.repository.review.ReviewSettingsRepository;
import org.unipod.unipoderpbackend.repository.submission.SubmissionDocumentRepository;
import org.unipod.unipoderpbackend.repository.submission.CaseStageHistoryRepository;
import org.unipod.unipoderpbackend.repository.submission.SubmissionRepository;
import org.unipod.unipoderpbackend.service.review.ReviewCommandService;
import org.unipod.unipoderpbackend.service.submission.RefinementRequestService;
import org.unipod.unipoderpbackend.dto.submission.OutcomeUpdateRequest;
import org.unipod.unipoderpbackend.service.submission.CaseFileService;
import org.unipod.unipoderpbackend.service.submission.SubmissionService;

@Service
public class CoordinatorFrontendService {
    private static final ZoneId ZONE = ZoneId.of("Africa/Kampala");
    private static final List<SubmissionStage> PIPELINE = List.of(SubmissionStage.SUBMITTED, SubmissionStage.FORWARDED, SubmissionStage.READY_FOR_REVIEW, SubmissionStage.IN_REVIEW, SubmissionStage.IMPROVEMENT_REQUESTED, SubmissionStage.CONFIRMED_AS_PROJECT, SubmissionStage.CLOSED);

    private final SubmissionRepository submissions;
    private final SubmissionDocumentRepository documents;
    private final ReviewSettingsRepository reviewSettings;
    private final ReviewAssignmentRepository reviewAssignments;
    private final ReviewRepository reviews;
    private final RefinementRequestRepository refinementRequests;
    private final RefinementRequestedChangeRepository refinementChanges;
    private final CaseRevisionRepository revisions;
    private final CaseStageHistoryRepository caseStageHistory;
    private final ApiUserRepository users;
    private final ReviewCommandService reviewCommands;
    private final RefinementRequestService refinementService;
    private final SubmissionService submissionService;
    private final CaseFileService caseFileService;
    private final Clock clock;

    public CoordinatorFrontendService(SubmissionRepository submissions, SubmissionDocumentRepository documents, ReviewSettingsRepository reviewSettings, ReviewAssignmentRepository reviewAssignments, ReviewRepository reviews, RefinementRequestRepository refinementRequests, RefinementRequestedChangeRepository refinementChanges, CaseRevisionRepository revisions, CaseStageHistoryRepository caseStageHistory, ApiUserRepository users, ReviewCommandService reviewCommands, RefinementRequestService refinementService, SubmissionService submissionService, CaseFileService caseFileService, Clock clock) {
        this.submissions = submissions;
        this.documents = documents;
        this.reviewSettings = reviewSettings;
        this.reviewAssignments = reviewAssignments;
        this.reviews = reviews;
        this.refinementRequests = refinementRequests;
        this.refinementChanges = refinementChanges;
        this.revisions = revisions;
        this.caseStageHistory = caseStageHistory;
        this.users = users;
        this.reviewCommands = reviewCommands;
        this.refinementService = refinementService;
        this.submissionService = submissionService;
        this.caseFileService = caseFileService;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public BriefList briefs() {
        var list = submissions.findAllByStageInOrderByUpdatedAtDescIdAsc(PIPELINE, PageRequest.of(0, 200)).getContent().stream().map(this::summary).toList();
        return new BriefList(list);
    }

    @Transactional(readOnly = true)
    public Brief brief(UUID id, Authentication auth) { return toBrief(getSubmission(id), auth); }

    @Transactional(readOnly = true)
    public ReviewerPool reviewers() {
        List<ReviewerOption> items = users.findAll().stream().filter(u -> u.isEnabled() && u.getRole() == ApiUserRole.REVIEWER)
                .map(u -> new ReviewerOption(u.getEmail(), displayName(u), "Reviewer")).sorted(Comparator.comparing(ReviewerOption::name, String.CASE_INSENSITIVE_ORDER)).toList();
        return new ReviewerPool(items);
    }

    @Transactional
    public Brief assignReviewers(UUID id, AssignReviewersRequest req, Authentication auth) {
        Submission s = getSubmission(id);
        if (s.getStage() != SubmissionStage.IN_REVIEW && s.getStage() != SubmissionStage.READY_FOR_REVIEW && s.getStage() != SubmissionStage.FORWARDED) throw new InvalidSubmissionException("Brief must be forwarded to a department before assigning reviewers.");
        String modeStr = clean(req.mode());
        ReviewMode mode = "SEQUENTIAL".equalsIgnoreCase(modeStr) ? ReviewMode.SEQUENTIAL : ReviewMode.PARALLEL;
        int needed = req.requiredReviews() == null ? Math.max(1, req.reviewerIds() == null ? 0 : req.reviewerIds().size()) : req.requiredReviews();
        LocalDate due = parseDate(req.dueDate());
        reviewCommands.saveSettings(id, new SaveReviewSettingsRequest(mode, needed, due, currentSettingsVersion(id)), auth);
        List<String> ids = req.reviewerIds() == null ? List.of() : req.reviewerIds();
        for (String reviewerId : ids) {
            if (reviewerId == null || reviewerId.isBlank()) continue;
            try { reviewCommands.assignReviewer(id, new AssignReviewerRequest(reviewerId, null), auth); } catch (Exception ignored) {}
        }
        return brief(id, auth);
    }

    @Transactional(readOnly = true)
    public DecisionView decision(UUID id, Authentication auth) {
        Submission s = getSubmission(id);
        Brief b = toBrief(s, auth);
        List<ReviewerDecision> decs = reviewerDecisions(id);
        boolean can = s.getStage() == SubmissionStage.IN_REVIEW;
        String locked = can ? null : "Decision can only be recorded while brief is under review.";
        return new DecisionView(b, decs, can, locked);
    }

    @Transactional
    public Brief recordDecision(UUID id, RecordDecisionRequest req, Authentication auth) {
        if (req == null) throw new InvalidSubmissionException("Request body is required.");
        String outcome = clean(req.outcome());
        String note = clean(req.note());
        if (outcome == null) throw new InvalidSubmissionException("outcome is required.");
        Submission s = getSubmission(id);
        OutcomeUpdateRequest mapped = mapOutcomeRequest(outcome, note, clean(req.sectorId()), s);
        caseFileService.saveOutcome(id, mapped, auth);
        return brief(id, auth);
    }

    private OutcomeUpdateRequest mapOutcomeRequest(String outcome, String note, String sectorId, Submission submission) {
        String decision = switch (outcome.toLowerCase(Locale.ROOT)) {
            case "confirmed", "approve", "approved" -> "CONFIRMED_AS_PROJECT";
            case "closed", "rejected", "reject" -> "CLOSED_WITH_REASON";
            case "needs_improvement", "improvement", "request_changes" -> "NEEDS_MORE_IMPROVEMENT";
            default -> throw new InvalidSubmissionException("Unsupported outcome: " + outcome);
        };
        String safeNote = note == null ? defaultOutcomeNote(decision) : note;
        UUID destination = null;
        if ("CONFIRMED_AS_PROJECT".equals(decision)) {
            String sector = sectorId != null ? sectorId : submission.getResponsibleSectorId() == null ? null : submission.getResponsibleSectorId().toString();
            if (sector == null) throw new InvalidSubmissionException("A destination department is required to confirm a project.");
            try { destination = UUID.fromString(sector); }
            catch (IllegalArgumentException ex) { throw new InvalidSubmissionException("sectorId must be a valid UUID."); }
        }
        LocalDate dueDate = "NEEDS_MORE_IMPROVEMENT".equals(decision) ? LocalDate.now(clock.withZone(ZONE)).plusDays(7) : null;
        List<String> requestedChanges = "NEEDS_MORE_IMPROVEMENT".equals(decision) ? List.of(safeNote) : null;
        Long version = submission.getVersion();
        if (version == null) throw new InvalidSubmissionException("Submission version is required.");
        return new OutcomeUpdateRequest(decision, safeNote, destination, dueDate, requestedChanges, version);
    }

    private static String defaultOutcomeNote(String decision) {
        return switch (decision) {
            case "CONFIRMED_AS_PROJECT" -> "Confirmed by coordinator.";
            case "CLOSED_WITH_REASON" -> "Closed by coordinator.";
            case "NEEDS_MORE_IMPROVEMENT" -> "Improvements requested by coordinator.";
            default -> "Coordinator decision recorded.";
        };
    }

    @Transactional(readOnly = true)
    public ImprovementList improvements() {
        var items = submissions.findAllByStageInOrderByUpdatedAtDescIdAsc(List.of(SubmissionStage.IMPROVEMENT_REQUESTED), PageRequest.of(0, 200)).getContent().stream().map(s -> {
            RefinementRequest rr = refinementRequests.findTopByBriefIdAndStatusOrderByCycleDesc(s.getId(), RefinementStatus.OPEN).orElse(null);
            return new ImprovementCase(s.getId().toString(), s.getCode(), nz(s.getTitle()), nz(s.getSubmitterName()), rr == null ? str(s.getUpdatedAt()) : str(rr.getRequestedAt()), rr == null || rr.getDueDate() == null ? null : rr.getDueDate().toString(), Math.max(1, s.getBriefVersion()), s.getStage().name());
        }).toList();
        return new ImprovementList(items);
    }

    @Transactional(readOnly = true)
    public ChangesView changes(UUID id, Authentication auth) {
        Submission s = getSubmission(id);
        Brief b = toBrief(s, auth);
        List<ReviewerDecision> decs = reviewerDecisions(id);
        Refinement r = latestRefinement(id);
        List<String> suggested = decs.stream().map(ReviewerDecision::comment).filter(this::hasText).limit(5).toList();
        boolean can = s.getStage() == SubmissionStage.IN_REVIEW || s.getStage() == SubmissionStage.READY_FOR_REVIEW || s.getStage() == SubmissionStage.FORWARDED;
        return new ChangesView(b, decs, r, suggested, can, can ? null : "Changes can only be requested while brief is in review.");
    }

    @Transactional
    public Brief requestChanges(UUID id, ChangeRequest req, Authentication auth) {
        Submission s = getSubmission(id);
        List<String> changes = req == null || req.requestedChanges() == null ? List.of() : req.requestedChanges().stream().filter(Objects::nonNull).map(String::trim).filter(x -> !x.isBlank()).toList();
        String note = clean(req == null ? null : req.note());
        LocalDate due = parseDate(req == null ? null : req.dueDate());
        if (s.getStage() != SubmissionStage.IMPROVEMENT_REQUESTED) {
            submissionService.advance(id, SubmissionStage.IMPROVEMENT_REQUESTED, auth.getName());
            s = getSubmission(id);
        }
        if (!changes.isEmpty() || note != null) {
            if (refinementRequests.findTopByBriefIdAndStatusOrderByCycleDesc(id, RefinementStatus.OPEN).isEmpty()) {
                refinementService.ask(s, RefinementSource.COORDINATOR, note == null ? String.join("; ", changes) : note, due == null ? LocalDate.now(clock.withZone(ZONE)).plusDays(7) : due, changes.isEmpty() ? List.of(note) : changes, auth.getName(), clock.instant());
            }
        }
        return brief(id, auth);
    }

    @Transactional(readOnly = true)
    public VersionsView versions(UUID id, Authentication auth) {
        Submission s = getSubmission(id);
        Brief b = toBrief(s, auth);
        List<BriefVersion> versions = revisions.findByBriefIdOrderByVersionNumberAsc(id).stream().map(r -> new BriefVersion(r.getVersionNumber(), str(r.getSubmittedAt()), nz(r.getSubmittedBy()), nz(r.getWhatChanged()), List.of(), nz(s.getTitle()), nz(s.getPurpose()), nz(s.getPurpose()), nz(s.getProblemAddressed()), List.of())).toList();
        if (versions.isEmpty()) {
            versions = List.of(new BriefVersion(1, str(s.getSubmittedAt() == null ? s.getCreatedAt() : s.getSubmittedAt()), nz(s.getSubmitterName()), "Initial submission", List.of(), nz(s.getTitle()), nz(s.getPurpose()), nz(s.getPurpose()), nz(s.getProblemAddressed()), List.of()));
        }
        List<ReviewRound> rounds = buildRounds(id);
        Refinement r = latestRefinement(id);
        boolean can = s.getStage() == SubmissionStage.IMPROVEMENT_REQUESTED;
        return new VersionsView(b, versions, rounds, r, can, can ? null : "A new version can only be recorded while improvement is requested.");
    }

    @Transactional
    public Brief recordVersion(UUID id, RecordVersionRequest req, Authentication auth) {
        Submission s = getSubmission(id);
        if (s.getStage() != SubmissionStage.IMPROVEMENT_REQUESTED) throw new InvalidSubmissionException("A new version can only be recorded while improvement is requested.");
        String summary = clean(req == null ? null : req.summaryOfChanges());
        if (summary == null) throw new InvalidSubmissionException("summaryOfChanges is required.");
        String addressed = req == null || req.addressedChanges() == null ? "" : req.addressedChanges().stream().filter(Objects::nonNull).map(String::trim).filter(x -> !x.isBlank()).distinct().collect(Collectors.joining("; "));
        String response = addressed.isBlank() ? summary : summary + " Addressed: " + addressed;
        if (response.length() > 2000) response = response.substring(0, 2000);
        RefinementRequest open = refinementRequests.findTopByBriefIdAndStatusOrderByCycleDesc(id, RefinementStatus.OPEN).orElseThrow(() -> new InvalidSubmissionException("No open refinement request exists for this case."));
        Instant now = clock.instant();
        String actor = auth.getName();
        refinementService.recordResponse(s, open, actor, response, now);
        SubmissionStage previous = s.getStage();
        s.reply(now);
        caseStageHistory.save(new org.unipod.unipoderpbackend.model.submission.CaseStageHistory(UUID.randomUUID(), id, previous, s.getStage(), actor, response, now));
        submissions.save(s);
        return brief(id, auth);
    }

    private Submission getSubmission(UUID id) { return submissions.findById(id).orElseThrow(() -> new SubmissionNotFoundException(id)); }

    private BriefSummary summary(Submission s) {
        return new BriefSummary(s.getId().toString(), s.getCode(), nz(s.getTitle()), mapCategory(s.getCategory()), s.getStage().name(), str(s.getUpdatedAt()), pendingAction(s));
    }

    private Brief toBrief(Submission s, Authentication auth) {
        ReviewSettings latest = reviewSettings.findTopByBriefIdOrderByRoundDesc(s.getId()).orElse(null);
        List<Assignment> assigns = new ArrayList<>();
        int completed = 0;
        String mode = latest == null ? "parallel" : latest.getMode().name().toLowerCase(Locale.ROOT);
        int required = latest == null ? 0 : latest.getReviewsNeeded();
        String due = latest == null || latest.getDueDate() == null ? null : latest.getDueDate().toString();
        if (latest != null) {
            List<ReviewAssignment> as = reviewAssignments.findByBriefIdAndRoundOrderByPositionAsc(s.getId(), latest.getRound());
            for (int i = 0; i < as.size(); i++) {
                ReviewAssignment a = as.get(i);
                Review rev = reviews.findByAssignmentId(a.getId()).orElse(null);
                String status = rev == null ? "pending" : rev.getDecision().name().toLowerCase(Locale.ROOT);
                if (rev != null) completed++;
                assigns.add(new Assignment(a.getReviewerId(), displayReviewer(a.getReviewerId()), mode, i + 1, Math.max(as.size(), required), status, str(a.getCreatedAt()), due));
            }
        }
        Refinement ref = latestRefinement(s.getId());
        Outcome outcome = s.getStage() == SubmissionStage.CONFIRMED_AS_PROJECT ? new Outcome("confirmed", nz(s.getOutcomeNote()), s.getProjectCode()) : s.getStage() == SubmissionStage.CLOSED ? new Outcome("closed", nz(s.getOutcomeNote()), null) : s.getStage() == SubmissionStage.IMPROVEMENT_REQUESTED ? new Outcome("needs_improvement", nz(s.getOutcomeNote()), null) : null;
        int docCount = documents.findAllBySubmissionIdOrderByCreatedAtAscIdAsc(s.getId()).size();
        int versionCount = Math.max(1, s.getBriefVersion());
        return new Brief(s.getId().toString(), s.getCode(), nz(s.getTitle()), mapCategory(s.getCategory()), s.getStage().name(), nz(s.getPurpose()), nz(s.getPurpose()), nz(s.getProblemAddressed()), nz(s.getSubmitterName()), ref, nz(s.getRegisteredBy()), s.getResponsibleSectorName(), docCount, versionCount, str(s.getSubmittedAt() == null ? s.getCreatedAt() : s.getSubmittedAt()), str(s.getUpdatedAt()), outcome, new ReviewPanel(mode, required, completed, due, assigns));
    }

    private List<ReviewerDecision> reviewerDecisions(UUID briefId) {
        ReviewSettings latest = reviewSettings.findTopByBriefIdOrderByRoundDesc(briefId).orElse(null);
        if (latest == null) return List.of();
        List<ReviewAssignment> as = reviewAssignments.findByBriefIdAndRoundOrderByPositionAsc(briefId, latest.getRound());
        List<ReviewerDecision> out = new ArrayList<>();
        for (int i = 0; i < as.size(); i++) {
            ReviewAssignment a = as.get(i);
            Review r = reviews.findByAssignmentId(a.getId()).orElse(null);
            out.add(new ReviewerDecision(a.getReviewerId(), displayReviewer(a.getReviewerId()), i + 1, as.size(), r == null ? "pending" : r.getDecision().name().toLowerCase(Locale.ROOT), r == null ? null : nz(r.getComment()), r == null ? null : str(r.getSubmittedAt())));
        }
        return out;
    }

    private List<ReviewRound> buildRounds(UUID briefId) {
        List<ReviewSettings> settings = reviewSettings.findByBriefIdOrderByRoundAsc(briefId);
        List<ReviewRound> rounds = new ArrayList<>();
        for (ReviewSettings rs : settings) {
            List<ReviewAssignment> as = reviewAssignments.findByBriefIdAndRoundOrderByPositionAsc(briefId, rs.getRound());
            List<ReviewerDecision> decs = new ArrayList<>();
            int completed = 0;
            for (int i = 0; i < as.size(); i++) {
                ReviewAssignment a = as.get(i); Review r = reviews.findByAssignmentId(a.getId()).orElse(null);
                if (r != null) completed++;
                decs.add(new ReviewerDecision(a.getReviewerId(), displayReviewer(a.getReviewerId()), i + 1, as.size(), r == null ? "pending" : r.getDecision().name().toLowerCase(Locale.ROOT), r == null ? null : nz(r.getComment()), r == null ? null : str(r.getSubmittedAt())));
            }
            Instant closed = decs.stream().map(ReviewerDecision::decidedAt).filter(Objects::nonNull).map(this::parseInstant).max(Comparator.naturalOrder()).orElse(null);
            rounds.add(new ReviewRound(rs.getRound(), 1, rs.getMode().name().toLowerCase(Locale.ROOT), rs.getReviewsNeeded(), completed, closed == null ? null : str(closed), decs));
        }
        return rounds;
    }

    private Refinement latestRefinement(UUID briefId) {
        RefinementRequest rr = refinementRequests.findTopByBriefIdAndStatusOrderByCycleDesc(briefId, RefinementStatus.OPEN).orElse(null);
        if (rr == null) {
            List<RefinementRequest> all = refinementRequests.findByBriefIdOrderByCycleAsc(briefId);
            if (!all.isEmpty()) rr = all.get(all.size() - 1);
        }
        if (rr == null) return null;
        List<String> changes = refinementChanges.findByRequestIdOrderByPositionAsc(rr.getId()).stream().map(c -> nz(c.getText())).toList();
        String status = rr.getStatus() == RefinementStatus.OPEN ? "open" : "resolved";
        return new Refinement(rr.getRequestedAt() == null ? null : str(rr.getRequestedAt()), rr.getDueDate() == null ? null : rr.getDueDate().toString(), nz(rr.getRequestedBy()), changes, nz(rr.getGuidanceNote()), status);
    }

    private Long currentSettingsVersion(UUID briefId) { return reviewSettings.findTopByBriefIdOrderByRoundDesc(briefId).map(ReviewSettings::getVersion).orElse(null); }
    private String pendingAction(Submission s) { return switch (s.getStage()) { case SUBMITTED, FORWARDED -> "Assign reviewers"; case READY_FOR_REVIEW, IN_REVIEW -> "Review / decide"; case IMPROVEMENT_REQUESTED -> "Await improvements"; case CONFIRMED_AS_PROJECT -> "Confirmed"; case CLOSED -> "Closed"; default -> "View"; }; }
    private String displayReviewer(String id) { return users.findByEmailIgnoreCase(id).map(this::displayName).orElse(id); }
    private String displayName(ApiUser u) { String n = clean(u.getEmail()); return n == null ? u.getEmail() : n; }
    private static String mapCategory(SubmissionCategory c) { return c == SubmissionCategory.STUDENT ? "student" : "general"; }
    private static String nz(String v) { return v == null ? "" : v; }
    private static String str(Instant i) { return i == null ? null : i.toString(); }
    private static String clean(String v) { return v == null || v.isBlank() ? null : v.trim(); }
    private boolean hasText(String v) { return v != null && !v.isBlank(); }
    private static LocalDate parseDate(String v) { try { return v == null || v.isBlank() ? null : LocalDate.parse(v.trim()); } catch (Exception e) { return null; } }
    private Instant parseInstant(String v) { try { return v == null ? Instant.EPOCH : Instant.parse(v); } catch (Exception e) { return Instant.EPOCH; } }
}
