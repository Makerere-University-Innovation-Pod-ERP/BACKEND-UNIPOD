package org.unipod.unipoderpbackend.dto.reception.frontend;
import java.util.List;
public record ReceptionBriefResponse(String id, String title, String category, ReceptionSubmitterResponse submitter, String purpose, String problemAddressed, String suggestedDepartmentId, List<ReceptionDocumentResponse> documents, String stage, String submittedAt, String updatedAt, List<ReceptionChecklistItemResponse> checklist, ReceptionOpenRequestResponse openRequest, String forwardedTo, List<ReceptionHistoryEntryResponse> history, ReceptionReplyResponse latestReply) {}
