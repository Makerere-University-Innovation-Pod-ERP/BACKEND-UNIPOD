package org.unipod.unipoderpbackend.dto.submitter;

import java.util.UUID;
import org.unipod.unipoderpbackend.model.auth.AccountKind;

/** The minimum staff need to pick a submitter account: no phone, no password state, nothing private. */
public record SubmitterSummary(
        UUID id,
        String email,
        String fullName,
        AccountKind accountKind,
        String studentNumber,
        String organisationName) {
}
