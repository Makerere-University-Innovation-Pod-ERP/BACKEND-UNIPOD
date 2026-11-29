package org.unipod.unipoderpbackend.repository.audit;

import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.unipod.unipoderpbackend.model.audit.AuditEntry;

public interface AuditEntryRepository extends JpaRepository<AuditEntry, UUID> {
    @Query("""
            select entry
            from AuditEntry entry
            where (coalesce(:actor, '') = '' or entry.actor = :actor)
              and (coalesce(:action, '') = '' or entry.action = :action)
              and (coalesce(:entityType, '') = '' or entry.entityType = :entityType)
              and (:entityId is null or entry.entityId = :entityId)
              and entry.occurredAt >= :from
              and entry.occurredAt < :to
            order by entry.occurredAt desc, entry.id desc
            """)
    Page<AuditEntry> search(
            @Param("actor") String actor,
            @Param("action") String action,
            @Param("entityType") String entityType,
            @Param("entityId") UUID entityId,
            @Param("from") Instant from,
            @Param("to") Instant to,
            Pageable pageable
    );

    @Query(value = """
            select *
            from audit_log entry
            where (coalesce(:actor, '') = '' or entry.actor = :actor)
              and (coalesce(:action, '') = '' or entry.action = :action)
              and (coalesce(:entityType, '') = '' or entry.entity_type = :entityType)
              and (cast(:entityId as uuid) is null or entry.entity_id = cast(:entityId as uuid))
              and (
                coalesce(:q, '') = '' or
                lower(entry.actor) like '%' || :qLower || '%' or
                lower(entry.action) like '%' || :qLower || '%' or
                lower(coalesce(entry.entity_type, '')) like '%' || :qLower || '%' or
                lower(coalesce(entry.request_id, '')) like '%' || :qLower || '%' or
                lower(coalesce(cast(entry.after_value as text), '')) like '%' || :qLower || '%' or
                lower(coalesce(cast(entry.before_value as text), '')) like '%' || :qLower || '%'
              )
              and (
                coalesce(:outcome, '') = '' or
                case
                  when coalesce(:outcome, '') = '' then true
                  when upper(coalesce(entry.after_value ->> 'outcome', entry.after_value ->> 'status', '')) like '%FAIL%' then 'FAILURE'
                  when upper(coalesce(entry.after_value ->> 'outcome', entry.after_value ->> 'status', '')) like '%ERROR%' then 'FAILURE'
                  when upper(coalesce(entry.after_value ->> 'outcome', entry.after_value ->> 'status', '')) like '%REJECT%' then 'FAILURE'
                  when upper(coalesce(entry.after_value ->> 'outcome', entry.after_value ->> 'status', '')) like '%DECLIN%' then 'FAILURE'
                  when upper(coalesce(entry.after_value ->> 'outcome', entry.after_value ->> 'status', '')) like '%SUCCESS%' then 'SUCCESS'
                  when upper(coalesce(entry.after_value ->> 'outcome', entry.after_value ->> 'status', '')) like '%OK%' then 'SUCCESS'
                  when upper(coalesce(entry.after_value ->> 'outcome', entry.after_value ->> 'status', '')) like '%COMPLETE%' then 'SUCCESS'
                  when upper(coalesce(entry.after_value ->> 'outcome', entry.after_value ->> 'status', '')) like '%APPROV%' then 'SUCCESS'
                  when lower(entry.action) like '%failed%' then 'FAILURE'
                  when lower(entry.action) like '%reject%' then 'FAILURE'
                  when lower(entry.action) like '%declin%' then 'FAILURE'
                  else 'SUCCESS'
                end = :outcome
              )
              and entry.occurred_at >= :from
              and entry.occurred_at < :to
            order by entry.occurred_at desc, entry.id desc
            """,
            countQuery = """
            select count(*)
            from audit_log entry
            where (coalesce(:actor, '') = '' or entry.actor = :actor)
              and (coalesce(:action, '') = '' or entry.action = :action)
              and (coalesce(:entityType, '') = '' or entry.entity_type = :entityType)
              and (cast(:entityId as uuid) is null or entry.entity_id = cast(:entityId as uuid))
              and (
                coalesce(:q, '') = '' or
                lower(entry.actor) like '%' || :qLower || '%' or
                lower(entry.action) like '%' || :qLower || '%' or
                lower(coalesce(entry.entity_type, '')) like '%' || :qLower || '%' or
                lower(coalesce(entry.request_id, '')) like '%' || :qLower || '%' or
                lower(coalesce(cast(entry.after_value as text), '')) like '%' || :qLower || '%' or
                lower(coalesce(cast(entry.before_value as text), '')) like '%' || :qLower || '%'
              )
              and (
                coalesce(:outcome, '') = '' or
                case
                  when coalesce(:outcome, '') = '' then true
                  when upper(coalesce(entry.after_value ->> 'outcome', entry.after_value ->> 'status', '')) like '%FAIL%' then 'FAILURE'
                  when upper(coalesce(entry.after_value ->> 'outcome', entry.after_value ->> 'status', '')) like '%ERROR%' then 'FAILURE'
                  when upper(coalesce(entry.after_value ->> 'outcome', entry.after_value ->> 'status', '')) like '%REJECT%' then 'FAILURE'
                  when upper(coalesce(entry.after_value ->> 'outcome', entry.after_value ->> 'status', '')) like '%DECLIN%' then 'FAILURE'
                  when upper(coalesce(entry.after_value ->> 'outcome', entry.after_value ->> 'status', '')) like '%SUCCESS%' then 'SUCCESS'
                  when upper(coalesce(entry.after_value ->> 'outcome', entry.after_value ->> 'status', '')) like '%OK%' then 'SUCCESS'
                  when upper(coalesce(entry.after_value ->> 'outcome', entry.after_value ->> 'status', '')) like '%COMPLETE%' then 'SUCCESS'
                  when upper(coalesce(entry.after_value ->> 'outcome', entry.after_value ->> 'status', '')) like '%APPROV%' then 'SUCCESS'
                  when lower(entry.action) like '%failed%' then 'FAILURE'
                  when lower(entry.action) like '%reject%' then 'FAILURE'
                  when lower(entry.action) like '%declin%' then 'FAILURE'
                  else 'SUCCESS'
                end = :outcome
              )
              and entry.occurred_at >= :from
              and entry.occurred_at < :to
            """,
            nativeQuery = true)
    Page<AuditEntry> searchForAdmin(
            @Param("actor") String actor,
            @Param("action") String action,
            @Param("entityType") String entityType,
            @Param("entityId") UUID entityId,
            @Param("q") String q,
            @Param("qLower") String qLower,
            @Param("outcome") String outcome,
            @Param("from") Instant from,
            @Param("to") Instant to,
            Pageable pageable
    );

    Page<AuditEntry> findByEntityTypeAndEntityIdOrderByOccurredAtDescIdDesc(
            String entityType,
            UUID entityId,
            Pageable pageable
    );
}
