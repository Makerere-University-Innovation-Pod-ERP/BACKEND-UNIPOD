package org.unipod.unipoderpbackend.exception.operations;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public class SignedContractDocumentRequiredException extends ResponseStatusException {
    public SignedContractDocumentRequiredException() {
        super(HttpStatus.UNPROCESSABLE_CONTENT,
                "A signed contract document must be uploaded before the contract can be marked as signed.");
    }
}
