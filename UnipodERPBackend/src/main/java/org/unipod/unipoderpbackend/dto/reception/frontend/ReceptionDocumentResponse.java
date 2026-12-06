package org.unipod.unipoderpbackend.dto.reception.frontend;

public record ReceptionDocumentResponse(
        String id,
        String name,
        String status,
        String contentType,
        String originalFilename
) {}
