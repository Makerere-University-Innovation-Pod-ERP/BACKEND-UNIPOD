package org.unipod.unipoderpbackend.service.submitter;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.unipod.unipoderpbackend.dto.submitter.MyTrainingAndMentorshipResponse;
import org.unipod.unipoderpbackend.model.training.TrainingParticipant;
import org.unipod.unipoderpbackend.model.training.TrainingSession;
import org.unipod.unipoderpbackend.repository.auth.ApiUserRepository;
import org.unipod.unipoderpbackend.repository.booking.BookingParticipantRepository;
import org.unipod.unipoderpbackend.repository.training.MentorshipFollowUpRepository;
import org.unipod.unipoderpbackend.repository.training.TrainingParticipantRepository;
import org.unipod.unipoderpbackend.repository.training.TrainingSessionRepository;

/** The submitter's own view of mentorship follow-ups, training seats and podcast/booking participation. */
@Service
public class MyTrainingAndMentorshipService {
    private final ApiUserRepository users;
    private final MentorshipFollowUpRepository followUps;
    private final TrainingParticipantRepository trainingParticipants;
    private final TrainingSessionRepository trainingSessions;
    private final BookingParticipantRepository bookingParticipants;

    public MyTrainingAndMentorshipService(
            ApiUserRepository users,
            MentorshipFollowUpRepository followUps,
            TrainingParticipantRepository trainingParticipants,
            TrainingSessionRepository trainingSessions,
            BookingParticipantRepository bookingParticipants) {
        this.users = users;
        this.followUps = followUps;
        this.trainingParticipants = trainingParticipants;
        this.trainingSessions = trainingSessions;
        this.bookingParticipants = bookingParticipants;
    }

    @Transactional(readOnly = true)
    public MyTrainingAndMentorshipResponse forSubmitter(String email) {
        UUID userId = users.findByEmailIgnoreCase(email).map(user -> user.getId()).orElse(null);
        if (userId == null) {
            return new MyTrainingAndMentorshipResponse(List.of(), List.of(), List.of());
        }
        var follow = followUps.findByMenteeUserIdOrderByScheduledDateDescIdDesc(userId).stream()
                .map(f -> new MyTrainingAndMentorshipResponse.FollowUp(
                        f.getId(), f.getTitle(), f.getMentor(), f.getScheduledDate(), f.getFocus(),
                        f.getStatus(), f.getPriority(), f.getProgramName(), f.getCohort(),
                        f.getOutcome(), f.getNextSteps(), f.getProgressPercent(), f.getUpdatedAt()))
                .toList();

        List<TrainingParticipant> seats = trainingParticipants.findActiveBySubmitterId(userId);
        Map<UUID, TrainingSession> sessions = trainingSessions
                .findAllById(seats.stream().map(TrainingParticipant::getSessionId).distinct().toList())
                .stream().collect(Collectors.toMap(TrainingSession::getId, s -> s));
        var training = seats.stream()
                .filter(seat -> sessions.containsKey(seat.getSessionId()))
                .map(seat -> {
                    TrainingSession session = sessions.get(seat.getSessionId());
                    return new MyTrainingAndMentorshipResponse.TrainingSession(
                            seat.getId(), session.getId(), session.getTitle(), session.getFacilitator(),
                            session.getStartsAt(), session.getEndsAt(), session.getVenue(),
                            seat.getStatus(), seat.getAttendance(), seat.isPassed(), seat.getFee());
                })
                .sorted(Comparator.comparing(MyTrainingAndMentorshipResponse.TrainingSession::startsAt).reversed())
                .toList();

        var bookings = bookingParticipants.findBookingsForParticipant(userId).stream()
                .map(b -> new MyTrainingAndMentorshipResponse.Booking(
                        b.getId(), b.getReference(), b.getFacility().getName(), b.getPurpose(),
                        b.getStartsAt(), b.getEndsAt(), b.getStatus()))
                .toList();
        return new MyTrainingAndMentorshipResponse(follow, training, bookings);
    }
}
