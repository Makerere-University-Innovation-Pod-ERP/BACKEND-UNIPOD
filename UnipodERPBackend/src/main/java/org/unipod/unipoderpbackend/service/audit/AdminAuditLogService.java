package org.unipod.unipoderpbackend.service.audit;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Locale;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.unipod.unipoderpbackend.dto.PageResponse;
import org.unipod.unipoderpbackend.dto.audit.ActivityFilter;
import org.unipod.unipoderpbackend.dto.audit.AdminAuditLogEntryResponse;
import org.unipod.unipoderpbackend.model.audit.AuditEntry;
import org.unipod.unipoderpbackend.model.authorization.Actor;
import org.unipod.unipoderpbackend.model.authorization.AuthorizationAction;
import org.unipod.unipoderpbackend.model.authorization.AuthorizationResource;
import org.unipod.unipoderpbackend.repository.audit.AuditEntryRepository;
import org.unipod.unipoderpbackend.service.authorization.AuthorizationService;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Service
public class AdminAuditLogService {
    private static final Instant BEGINNING = Instant.EPOCH;
    private static final Instant END_OF_TIME = Instant.parse("9999-12-31T00:00:00Z");
    private static final AuthorizationResource AUDIT_LOG =
            new AuthorizationResource("audit_log", null, null, java.util.Set.of(), null);

    private final AuditEntryRepository entries;
    private final AuthorizationService authorization;
    private final ObjectMapper objectMapper;
    private final java.time.Clock clock;

    public AdminAuditLogService(AuditEntryRepository entries, AuthorizationService authorization, ObjectMapper objectMapper, java.time.Clock clock) {
        this.entries = entries;
        this.authorization = authorization;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminAuditLogEntryResponse> search(Actor actor, String q, String actorFilter, String action, String outcome, LocalDate from, LocalDate to, int page, int size) {
        authorization.authorize(actor, AuthorizationAction.AUDIT_VIEW, AUDIT_LOG);
        ZoneId zone = clock.getZone();
        Instant fromI = from == null ? BEGINNING : from.atStartOfDay(zone).toInstant();
        Instant toI = to == null ? END_OF_TIME : to.plusDays(1).atStartOfDay(zone).toInstant();
        if (!fromI.isBefore(toI)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "'from' must be on or before 'to'.");
        String qNorm = blankToNull(q);
        String qLower = qNorm == null ? null : qNorm.toLowerCase(Locale.ROOT);
        String outcomeNorm = blankToNull(outcome);
        if (outcomeNorm != null) outcomeNorm = outcomeNorm.toUpperCase(Locale.ROOT);
        var result = entries.searchForAdmin(normaliseEmail(actorFilter), blankToNull(action), null, null, qNorm, qLower, outcomeNorm, fromI, toI, PageRequest.of(page, size));
        return PageResponse.from(result.map(this::toResponse));
    }

    private AdminAuditLogEntryResponse toResponse(AuditEntry e) {
        JsonNode after = fromJson(e.getAfterValue());
        JsonNode before = fromJson(e.getBeforeValue());
        String outcome = resolveOutcome(e.getAction(), after);
        String summary = firstText(after, "summary", "message", "subject", "description");
        if (summary == null) summary = humanize(e.getAction());
        String description = firstText(after, "description", "details", "reason", "note");
        if (description == null) description = firstText(before, "description");
        if (description == null) description = "";
        String ip = firstText(after, "ipAddress", "ip", "remoteAddress");
        String resourceType = e.getEntityType() == null ? "" : e.getEntityType();
        return new AdminAuditLogEntryResponse(e.getId(), e.getOccurredAt(), e.getActor(), e.getActorRole(), e.getAction(), summary, description, resourceType, e.getEntityId(), outcome, ip, e.getRequestId(), e.getDepartmentId());
    }

    private String resolveOutcome(String action, JsonNode after) {
        String explicit = firstText(after, "outcome", "status", "result");
        if (explicit != null) {
            String u = explicit.toUpperCase(Locale.ROOT);
            if (u.contains("FAIL") || u.contains("ERROR") || u.contains("REJECT") || u.contains("DECLIN")) return "FAILURE";
            if (u.contains("SUCCESS") || u.contains("OK") || u.contains("COMPLETE") || u.contains("APPROV")) return "SUCCESS";
        }
        String a = action == null ? "" : action.toLowerCase(Locale.ROOT);
        if (a.contains("failed") || a.contains("reject") || a.contains("declin")) return "FAILURE";
        return "SUCCESS";
    }

    private String firstText(JsonNode node, String... fields) {
        if (node == null || node.isNull()) return null;
        for (String f : fields) {
            JsonNode v = node.get(f);
            if (v != null && !v.isNull()) {
                String t = v.isString() ? v.stringValue() : v.toString();
                if (t != null && !t.isBlank() && !"null".equalsIgnoreCase(t)) return t.trim();
            }
        }
        return null;
    }

    private JsonNode fromJson(String json) { try { return json == null ? null : objectMapper.readTree(json); } catch (Exception ex) { return null; } }
    private static String normaliseEmail(String email) { String v = blankToNull(email); return v == null ? null : v.toLowerCase(Locale.ROOT); }
    private static String blankToNull(String v) { return v == null || v.isBlank() ? null : v.trim(); }
    private static String humanize(String action) {
        if (action == null || action.isBlank()) return "Activity";
        String s = action.replace('.', ' ').replace('_', ' ').trim();
        return s.isEmpty() ? "Activity" : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
