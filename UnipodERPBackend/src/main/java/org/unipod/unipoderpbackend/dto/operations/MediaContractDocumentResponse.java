package org.unipod.unipoderpbackend.dto.operations;

import java.time.Instant;
import java.util.UUID;

public record MediaContractDocumentResponse(
        UUID id,
        UUID contractId,
        String name,
        String originalFilename,
        String contentType,
        Long fileSize,
        Instant uploadedAt,
        String uploadedBy,
        String downloadUrl
) {}
