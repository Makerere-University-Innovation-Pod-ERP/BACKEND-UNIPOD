package org.unipod.unipoderpbackend.repository.operations;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.unipod.unipoderpbackend.model.operations.MediaRequest;

public interface MediaRequestRepository extends JpaRepository<MediaRequest, UUID> {
    @Query(value = "SELECT nextval('media_request_code_seq')", nativeQuery = true)
    long nextCodeSeq();
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from MediaRequest m where m.id = :id")
    Optional<MediaRequest> findByIdForUpdate(@Param("id") UUID id);
    /** A request with the name of its studio; used by the media board. */
    interface BoardRow {
        MediaRequest getRequest();

        String getStudio();
    }

    // Matches ix_media_requests_updated. The board shows every status so closed requests stay
    // visible read-only; cancelled requests used to be hidden (D-039).
    @Query("""
            select m as request, f.name as studio
            from MediaRequest m left join Facility f on f.id = m.studioId
            order by m.updatedAt desc, m.id asc
            """)
    List<BoardRow> findBoard();

    interface StudioRow {
        UUID getId();

        String getName();
    }

    @Query("select f.id as id, f.name as name from Facility f where f.id in :ids order by f.name")
    List<StudioRow> findStudios(@Param("ids") Collection<UUID> ids);

    @Query("select f.name from Facility f where f.id = :id")
    Optional<String> findStudioName(@Param("id") UUID id);

    @Query("select count(f) > 0 from Facility f where f.id = :id")
    boolean studioExists(@Param("id") UUID id);

    List<MediaRequest> findAllByOrderByUpdatedAtDesc();
    List<MediaRequest> findAllByStatusOrderByUpdatedAtDesc(String status);
    List<MediaRequest> findAllByBriefIdOrderByUpdatedAtDesc(UUID briefId);
    List<MediaRequest> findAllByBriefIdAndStatusOrderByUpdatedAtDesc(UUID briefId, String status);
    boolean existsByBriefIdAndIdNotAndStatusNotIn(UUID briefId, UUID id, Collection<String> statuses);
    boolean existsByBriefId(UUID briefId);
    List<MediaRequest> findAllBySubmitterIdOrderByUpdatedAtDesc(String submitterId);
    List<MediaRequest> findAllBySubmitterIdAndStatusOrderByUpdatedAtDesc(String submitterId, String status);
    List<MediaRequest> findAllBySubmitterIdAndBriefIdOrderByUpdatedAtDesc(String submitterId, UUID briefId);
    List<MediaRequest> findAllBySubmitterIdAndBriefIdAndStatusOrderByUpdatedAtDesc(
            String submitterId, UUID briefId, String status);

    @Query("""
            select m.id from MediaRequest m
            where m.status = 'SCHEDULED'
              and m.scheduledAt is not null
              and m.scheduledAt <= :now
            order by m.scheduledAt asc, m.id asc
            """)
    List<UUID> findDueScheduledIds(@Param("now") Instant now, Limit limit);

    @Query("""
            select m.id from MediaRequest m
            where m.status = 'SCHEDULED'
              and m.scheduledAt is not null
              and m.reminderSentAt is null
              and m.scheduledAt > :now
              and m.scheduledAt <= :until
            order by m.scheduledAt asc, m.id asc
            """)
    List<UUID> findReminderDueIds(@Param("now") Instant now, @Param("until") Instant until, Limit limit);

    @Query("""
            select m.id from MediaRequest m
            where m.status in ('SCHEDULED', 'IN_PRODUCTION')
              and m.slaDueAt is not null
              and m.slaDueAt <= :now
              and m.overdueReminderSentAt is null
            order by m.slaDueAt asc, m.id asc
            """)
    List<UUID> findOverdueSlaIds(@Param("now") Instant now, Limit limit);
}
