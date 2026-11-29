package org.unipod.unipoderpbackend.dto.reception.frontend;
public record ReceptionBriefSummaryResponse(String id, String title, String category, String submitterName, String stage, String submittedAt, String updatedAt, int missingCount, String dueDate) {}
