package org.unipod.unipoderpbackend.dto.training;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Pattern;
import java.util.UUID;
import org.unipod.unipoderpbackend.model.auth.AccountKind;

/**
 * Registers a training participant. {@code acceptedRulesVersion} is the server-issued fingerprint
 * of the current required rules; older callers remain valid when no required rules are published.
 */
public record RegisterParticipantRequest(
        @NotBlank @Size(max = 200) String name,
        @NotBlank @Size(max = 50) String regNumber,
        @NotBlank @Size(max = 200) String department,
        @Email @Size(max = 254) String contactEmail,
        AccountKind participantType,
        @Pattern(regexp = "^[a-fA-F0-9]{32}$") String acceptedRulesVersion,
        UUID submitterId) {

    public RegisterParticipantRequest(
            String name, String regNumber, String department, String contactEmail,
            AccountKind participantType, String acceptedRulesVersion) {
        this(name, regNumber, department, contactEmail, participantType, acceptedRulesVersion, null);
    }

    public RegisterParticipantRequest(String name, String regNumber, String department, String contactEmail) {
        this(name, regNumber, department, contactEmail, null, null, null);
    }

    /** Compatibility constructor for callers that specify participant type but have no rules token. */
    public RegisterParticipantRequest(
            String name, String regNumber, String department, String contactEmail, AccountKind participantType) {
        this(name, regNumber, department, contactEmail, participantType, null, null);
    }
}
