package org.unipod.unipoderpbackend.repository.training;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.unipod.unipoderpbackend.model.training.TrainingParticipant;

public interface TrainingParticipantRepository extends JpaRepository<TrainingParticipant, UUID> {
    Optional<TrainingParticipant> findByInvoiceId(UUID invoiceId);

    boolean existsBySessionId(UUID sessionId);

    @Query("""
            select p from TrainingParticipant p
            where p.submitterId = :submitterId
              and p.status <> org.unipod.unipoderpbackend.model.training.RegistrationStatus.CANCELLED
            order by p.registeredAt desc, p.id desc
            """)
    List<TrainingParticipant> findActiveBySubmitterId(@Param("submitterId") UUID submitterId);

    @Query("""
            select count(p) > 0 from TrainingParticipant p
            where p.sessionId = :sessionId
              and p.submitterId = :submitterId
              and p.status <> org.unipod.unipoderpbackend.model.training.RegistrationStatus.CANCELLED
            """)
    boolean existsActiveSubmitter(@Param("sessionId") UUID sessionId, @Param("submitterId") UUID submitterId);

    @Query("""
            select p from TrainingParticipant p
            where p.sessionId in :sessionIds
              and p.status <> org.unipod.unipoderpbackend.model.training.RegistrationStatus.CANCELLED
            order by p.sessionId asc, p.registeredAt asc, p.id asc
            """)
    List<TrainingParticipant> findActiveBySessionIds(@Param("sessionIds") Collection<UUID> sessionIds);

    @Query("""
            select p from TrainingParticipant p
            where p.sessionId = :sessionId
              and p.status <> org.unipod.unipoderpbackend.model.training.RegistrationStatus.CANCELLED
            order by p.registeredAt asc, p.id asc
            """)
    List<TrainingParticipant> findActiveBySessionId(@Param("sessionId") UUID sessionId);

    @Query("""
            select p from TrainingParticipant p
            where p.id = :participantId
              and p.sessionId = :sessionId
              and p.status <> org.unipod.unipoderpbackend.model.training.RegistrationStatus.CANCELLED
            """)
    Optional<TrainingParticipant> findActive(
            @Param("sessionId") UUID sessionId, @Param("participantId") UUID participantId);

    @Query("""
            select count(p) from TrainingParticipant p
            where p.sessionId = :sessionId
              and p.status <> org.unipod.unipoderpbackend.model.training.RegistrationStatus.CANCELLED
            """)
    long countSeats(@Param("sessionId") UUID sessionId);

    @Query("""
            select count(p) > 0 from TrainingParticipant p
            where p.sessionId = :sessionId
              and lower(p.regNumber) = lower(:regNumber)
              and p.status <> org.unipod.unipoderpbackend.model.training.RegistrationStatus.CANCELLED
            """)
    boolean existsActiveRegNumber(@Param("sessionId") UUID sessionId, @Param("regNumber") String regNumber);

    @Query("""
            select p from TrainingParticipant p
            where p.sessionId = :sessionId
              and p.id in :ids
              and p.status <> org.unipod.unipoderpbackend.model.training.RegistrationStatus.CANCELLED
            """)
    List<TrainingParticipant> findAllBySessionIdAndIdIn(@Param("sessionId") UUID sessionId, @Param("ids") Collection<UUID> ids);

    @Query("""
            select p from TrainingParticipant p
            where p.sessionId = :sessionId
              and p.userId in :userIds
              and p.status <> org.unipod.unipoderpbackend.model.training.RegistrationStatus.CANCELLED
            """)
    List<TrainingParticipant> findAllBySessionIdAndUserIdIn(
            @Param("sessionId") UUID sessionId, @Param("userIds") Collection<String> userIds);

    @Query("""
            select count(distinct p.sessionId)
            from TrainingParticipant p, TrainingSession s
            where s.id = p.sessionId
              and lower(p.contactEmail) = lower(:email)
              and p.status <> org.unipod.unipoderpbackend.model.training.RegistrationStatus.CANCELLED
              and s.published = true
              and s.startsAt >= :now
            """)
    long countUpcomingSessionsForEmail(
            @Param("email") String email,
            @Param("now") Instant now
    );
}
