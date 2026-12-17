package org.unipod.unipoderpbackend.controller.media;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** Media request rows for the board tests, inserted with SQL so any stored status can be seeded. */
final class MediaBoardTestData {
    static final String[] READ_ROLES = {
            "ADMINISTRATOR", "DEPARTMENT_COORDINATOR", "INNOVATION_COORDINATOR", "RECEPTIONIST",
            "REVIEWER", "SECTOR_OFFICER", "IP_LIAISON", "FINANCE_OFFICER", "OBSERVER"
    };
    // Every role that must be refused on a MANAGE endpoint.
    static final String[] NON_MANAGE_ROLES = {
            "INNOVATION_COORDINATOR", "RECEPTIONIST", "REVIEWER",
            "SECTOR_OFFICER", "IP_LIAISON", "FINANCE_OFFICER", "OBSERVER", "SUBMITTER"
    };

    private MediaBoardTestData() {
    }

    static UUID request(JdbcTemplate jdbcTemplate, String title, String status, Instant updatedAt) {
        return request(jdbcTemplate, title, status, updatedAt, null, null, null, null);
    }

    static UUID request(JdbcTemplate jdbcTemplate, String title, String status, Instant updatedAt,
                        UUID studioId, String assignee, Instant scheduledAt, String description) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO media_requests (id, code, submitter_id, title, status, created_at, updated_at, "
                        + "studio_id, assignee, scheduled_at, description) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                id, "MRQ-T-" + id.toString().substring(0, 8), "owner@test.local", title, status,
                Timestamp.from(updatedAt), Timestamp.from(updatedAt), studioId, assignee,
                scheduledAt == null ? null : Timestamp.from(scheduledAt), description);
        return id;
    }

    /** A board request with the SLA deadline left by a payment-confirmed auto-schedule. */
    static UUID requestWithSla(JdbcTemplate jdbcTemplate, String title, String status, Instant updatedAt,
                               Instant slaDueAt) {
        UUID id = request(jdbcTemplate, title, status, updatedAt);
        if (slaDueAt != null) {
            jdbcTemplate.update("UPDATE media_requests SET sla_due_at = ? WHERE id = ?",
                    Timestamp.from(slaDueAt), id);
        }
        return id;
    }

    /** A media request linked to a brief, for delivery tests that reference uploaded documents. */
    static UUID requestForBrief(JdbcTemplate jdbcTemplate, UUID briefId, String status, Instant updatedAt) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO media_requests (id, code, brief_id, submitter_id, title, status, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                id, "MRQ-T-" + id.toString().substring(0, 8), briefId, "owner@test.local",
                "Brief-linked media", status, Timestamp.from(updatedAt), Timestamp.from(updatedAt));
        return id;
    }

    static UUID brief(JdbcTemplate jdbcTemplate, String submitterId, Instant at) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO submissions (
                    id, category, title, purpose, problem_addressed, registered_by,
                    submitter_id, stage, code, received_at, receiving_officer, created_at, updated_at
                ) VALUES (?, 'GENERAL', 'Media brief', 'Purpose', 'Problem',
                    'reception@test.local', ?, 'FORWARDED', ?, ?, 'reception@test.local', ?, ?)
                """, id, submitterId, "BRF-" + id.toString().substring(0, 8), Timestamp.from(at),
                Timestamp.from(at), Timestamp.from(at));
        return id;
    }

    static UUID document(JdbcTemplate jdbcTemplate, UUID briefId, String name, String fileReference, Instant at) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO documents (
                    id, submission_id, name, document_type, status, file_reference,
                    content_type, file_size, original_filename, version, created_by, created_at
                ) VALUES (?, ?, ?, 'OTHER', 'SUBMITTED', ?, 'video/mp4', 2048, ?, 1, 'media@test.local', ?)
                """, id, briefId, name, fileReference, name + ".mp4", Timestamp.from(at));
        return id;
    }
}
