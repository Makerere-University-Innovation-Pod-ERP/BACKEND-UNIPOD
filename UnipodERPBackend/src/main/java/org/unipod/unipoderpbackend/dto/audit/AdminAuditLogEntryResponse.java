package org.unipod.unipoderpbackend.dto.audit;

import java.time.Instant;
import java.util.UUID;

public record AdminAuditLogEntryResponse(
        UUID id,
        Instant occurredAt,
        String actor,
        String actorRole,
        String action,
        String summary,
        String description,
        String resourceType,
        UUID resourceId,
        String outcome,
        String ipAddress,
        String requestId,
        UUID departmentId
) {
}
