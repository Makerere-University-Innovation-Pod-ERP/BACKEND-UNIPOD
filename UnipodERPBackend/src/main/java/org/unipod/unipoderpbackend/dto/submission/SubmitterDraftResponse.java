package org.unipod.unipoderpbackend.dto.submission;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.unipod.unipoderpbackend.model.submission.DocumentStatus;
import org.unipod.unipoderpbackend.model.submission.DocumentType;
import org.unipod.unipoderpbackend.model.submission.RecommendationLetterStatus;
import org.unipod.unipoderpbackend.model.submission.ServiceRequester;
import org.unipod.unipoderpbackend.model.submission.Submission;
import org.unipod.unipoderpbackend.model.submission.SubmissionCategory;
import org.unipod.unipoderpbackend.model.submission.SubmissionDocument;

public record SubmitterDraftResponse(
        UUID id,
        SubmissionCategory category,
        String title,
        String purpose,
        String problemAddressed,
        String studentNumber,
        String programme,
        String supervisor,
        RecommendationLetterStatus recommendationLetterStatus,
        String serviceRequested,
        ServiceRequester serviceRequester,
        String department,
        String expectedResult,
        Instant preferredAt,
        String submitterPhone,
        String acceptedRulesVersion,
        List<StoredDocument> documents
) {
    public static SubmitterDraftResponse from(
            Submission submission,
            List<SubmissionDocument> documents
    ) {
        return new SubmitterDraftResponse(
                submission.getId(),
                submission.getCategory(),
                submission.getTitle(),
                submission.getPurpose(),
                submission.getProblemAddressed(),
                submission.getStudentNumber(),
                submission.getProgramme(),
                submission.getSupervisor(),
                submission.getRecommendationLetterStatus(),
                submission.getServiceRequested(),
                submission.getServiceRequester(),
                submission.getDepartment(),
                submission.getExpectedResult(),
                submission.getPreferredAt(),
                submission.getSubmitterPhone(),
                submission.getAcceptedRulesVersion(),
                documents.stream().map(StoredDocument::from).toList()
        );
    }

    public record StoredDocument(
            UUID id,
            String name,
            String originalFilename,
            DocumentType documentType,
            DocumentStatus status
    ) {
        private static StoredDocument from(SubmissionDocument document) {
            return new StoredDocument(
                    document.getId(),
                    document.getName(),
                    document.getOriginalFilename(),
                    document.getDocumentType(),
                    document.getStatus()
            );
        }
    }
}
