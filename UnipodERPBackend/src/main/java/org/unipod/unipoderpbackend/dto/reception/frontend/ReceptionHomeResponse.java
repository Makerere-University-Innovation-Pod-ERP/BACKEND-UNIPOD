package org.unipod.unipoderpbackend.dto.reception.frontend;
import java.util.List;
public record ReceptionHomeResponse(ReceptionCountersResponse counters, List<ReceptionBriefSummaryResponse> items) {}
