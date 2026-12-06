package org.unipod.unipoderpbackend.dto.reception.frontend;

import java.util.List;

/** The submitter's latest answer to a more-information request, as reception sees it. */
public record ReceptionReplyResponse(
        String repliedAt,
        String repliedBy,
        String note,
        List<Answer> answers
) {
    /** One requested item the reply settled, with the file that answered it when there is one. */
    public record Answer(String label, String kind, String documentId, String documentName) {}
}
