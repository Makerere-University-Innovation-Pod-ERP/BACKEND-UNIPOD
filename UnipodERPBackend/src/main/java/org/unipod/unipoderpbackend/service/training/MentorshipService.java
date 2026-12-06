package org.unipod.unipoderpbackend.service.training;

import java.time.Clock;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.unipod.unipoderpbackend.dto.training.CreateFollowUpRequest;
import org.unipod.unipoderpbackend.dto.training.FollowUpResponse;
import org.unipod.unipoderpbackend.dto.training.UpdateFollowUpRequest;
import org.unipod.unipoderpbackend.exception.training.TrainingConflictException;
import org.unipod.unipoderpbackend.exception.training.TrainingNotFoundException;
import org.unipod.unipoderpbackend.model.audit.AuditEvent;
import org.unipod.unipoderpbackend.model.auth.ApiUser;
import org.unipod.unipoderpbackend.model.authorization.Actor;
import org.unipod.unipoderpbackend.model.notification.NotificationEvent;
import org.unipod.unipoderpbackend.model.notification.NotificationType;
import org.unipod.unipoderpbackend.model.operations.DepartmentCode;
import org.unipod.unipoderpbackend.model.training.FollowUpStatus;
import org.unipod.unipoderpbackend.model.training.MentorshipFollowUp;
import org.unipod.unipoderpbackend.repository.training.MentorshipFollowUpRepository;
import org.unipod.unipoderpbackend.service.audit.AuditService;
import org.unipod.unipoderpbackend.service.notification.NotificationService;
import org.unipod.unipoderpbackend.service.submitter.SubmitterDirectoryService;

/**
 * Mentorship follow-ups. Audit entries carry ids, status and flags only: the mentee, the mentor,
 * the title and the notes text are personal and stay out of the audit log (D-027).
 */
@Service
public class MentorshipService {
    private static final String FOLLOW_UP_ENTITY = "mentorship_follow_up";

    private final MentorshipFollowUpRepository followUps;
    private final AuditService audit;
    private final Clock clock;
    private final SubmitterDirectoryService submitters;
    private final NotificationService notifications;

    public MentorshipService(
            MentorshipFollowUpRepository followUps,
            AuditService audit,
            Clock clock,
            SubmitterDirectoryService submitters,
            NotificationService notifications) {
        this.followUps = followUps;
        this.audit = audit;
        this.clock = clock;
        this.submitters = submitters;
        this.notifications = notifications;
    }

    @Transactional
    public FollowUpResponse create(CreateFollowUpRequest request, Actor actor) {
        MentorshipFollowUp followUp = new MentorshipFollowUp(
                UUID.randomUUID(),
                request.title(),
                request.mentee(),
                request.mentor(),
                request.scheduledDate(),
                request.focus(),
                request.priority(),
                request.notes(),
                DepartmentCode.MULTIMEDIA,
                request.programName(),
                request.cohort(),
                request.outcome(),
                request.nextSteps(),
                request.progressPercent() == null ? 0 : request.progressPercent(),
                clock.instant());
        ApiUser mentee = request.menteeUserId() == null ? null : submitters.requireSubmitter(request.menteeUserId());
        if (mentee != null) {
            followUp.linkMentee(mentee.getId());
        }
        followUps.saveAndFlush(followUp);
        audit.log(AuditEvent.created(
                actor,
                "training.follow_up.created",
                FOLLOW_UP_ENTITY,
                followUp.getId(),
                Map.of("status", followUp.getStatus().name(),
                        "priority", followUp.getPriority().name(),
                        "scheduledDate", followUp.getScheduledDate().toString(),
                        "menteeLinked", mentee != null)));
        if (mentee != null) {
            notifications.publish(new NotificationEvent(
                    NotificationType.MENTORSHIP_FOLLOW_UP_SCHEDULED,
                    Set.of(mentee.getEmail()),
                    "Mentorship follow-up scheduled",
                    "A mentorship follow-up \"" + abbreviate(followUp.getTitle(), 120)
                            + "\" has been scheduled for " + followUp.getScheduledDate() + ".",
                    FOLLOW_UP_ENTITY,
                    followUp.getId()));
        }
        return FollowUpResponse.from(followUp);
    }

    @Transactional
    public FollowUpResponse update(UUID id, UpdateFollowUpRequest request, Actor actor) {
        MentorshipFollowUp followUp = followUps.findById(id).orElseThrow(TrainingNotFoundException::followUp);
        requireMultimediaScope(actor, followUp);
        if (request.version() != null && request.version() != followUp.getVersion()) {
            throw staleFollowUp();
        }
        String beforeStatus = followUp.getStatus().name();
        String beforeNotes = followUp.getNotes();
        String beforeOutcome = followUp.getOutcome();
        String beforeNextSteps = followUp.getNextSteps();
        int beforeProgress = followUp.getProgressPercent();
        followUp.update(
                request.status(),
                request.notes(),
                request.outcome(),
                request.nextSteps(),
                request.progressPercent(),
                clock.instant());
        boolean notesChanged = !beforeNotes.equals(followUp.getNotes());
        boolean detailsChanged = notesChanged
                || !beforeOutcome.equals(followUp.getOutcome())
                || !beforeNextSteps.equals(followUp.getNextSteps())
                || beforeProgress != followUp.getProgressPercent();
        boolean statusChanged = !beforeStatus.equals(followUp.getStatus().name());
        if (!statusChanged && !detailsChanged) {
            return FollowUpResponse.from(followUp);
        }
        try {
            followUps.saveAndFlush(followUp);
        } catch (ObjectOptimisticLockingFailureException concurrentEdit) {
            throw staleFollowUp();
        }
        audit.log(AuditEvent.changed(
                actor,
                "training.follow_up.updated",
                FOLLOW_UP_ENTITY,
                id,
                Map.of("status", beforeStatus),
                Map.of(
                        "status", followUp.getStatus().name(),
                        "notesChanged", notesChanged,
                        "detailsChanged", detailsChanged)));
        notifyMenteeOfUpdate(followUp, statusChanged);
        return FollowUpResponse.from(followUp);
    }

    @Transactional
    public void delete(UUID id, Actor actor) {
        MentorshipFollowUp followUp = followUps.findById(id).orElseThrow(TrainingNotFoundException::followUp);
        requireMultimediaScope(actor, followUp);
        if (followUp.getStatus() == FollowUpStatus.COMPLETED) {
            throw new TrainingConflictException("A completed follow-up cannot be deleted.");
        }
        audit.log(AuditEvent.changed(
                actor,
                "training.follow_up.deleted",
                FOLLOW_UP_ENTITY,
                id,
                Map.of(
                        "status", followUp.getStatus().name(),
                        "priority", followUp.getPriority().name(),
                        "scheduledDate", followUp.getScheduledDate().toString()),
                null));
        followUps.delete(followUp);
        followUps.flush();
    }

    /** Tells a linked mentee about progress; private notes are never put in the message. */
    private void notifyMenteeOfUpdate(MentorshipFollowUp followUp, boolean statusChanged) {
        if (followUp.getMenteeUserId() == null) {
            return;
        }
        submitters.findActiveEmail(followUp.getMenteeUserId()).ifPresent(email -> notifications.publish(
                new NotificationEvent(
                        NotificationType.MENTORSHIP_FOLLOW_UP_UPDATED,
                        Set.of(email),
                        "Mentorship follow-up updated",
                        statusChanged
                                ? "Your follow-up \"" + abbreviate(followUp.getTitle(), 100) + "\" is now "
                                        + followUp.getStatus().name().replace('_', ' ').toLowerCase() + "."
                                : "Your follow-up \"" + abbreviate(followUp.getTitle(), 100)
                                        + "\" has new progress details.",
                        FOLLOW_UP_ENTITY,
                        followUp.getId())));
    }

    private static String abbreviate(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max - 1) + "…";
    }

    private static void requireMultimediaScope(Actor actor, MentorshipFollowUp followUp) {
        if (actor.role() == org.unipod.unipoderpbackend.model.auth.ApiUserRole.MULTIMEDIA_OFFICER
                && followUp.getDepartmentCode() != DepartmentCode.MULTIMEDIA) {
            throw new AccessDeniedException("The Multimedia Officer can only access Multimedia follow-ups.");
        }
    }

    private static TrainingConflictException staleFollowUp() {
        return new TrainingConflictException("This follow-up was changed by someone else. Reload it and try again.");
    }
}
