package org.unipod.unipoderpbackend.dto.training;

import java.util.List;

/** Summary metrics and the scoped training and mentorship records visible to the caller. */
public record TrainingOverviewResponse(
        long upcomingSessions,
        long seatsFilled,
        long totalSeats,
        long mentorshipFollowUps,
        List<SessionResponse> sessions,
        List<FollowUpResponse> followUps) {
}
