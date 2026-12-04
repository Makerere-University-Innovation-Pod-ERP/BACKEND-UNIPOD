package org.unipod.unipoderpbackend.dto.training;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Pattern;
import org.unipod.unipoderpbackend.model.auth.AccountKind;

public record RegisterParticipantRequest(
        @NotBlank @Size(max = 200) String name,
        @NotBlank @Size(max = 50) String regNumber,
        @NotBlank @Size(max = 200) String department,
        @Email @Size(max = 254) String contactEmail,
        AccountKind participantType,
        @Pattern(regexp = "^[a-fA-F0-9]{32}$") String acceptedRulesVersion) {

    public RegisterParticipantRequest(String name, String regNumber, String department, String contactEmail) {
        this(name, regNumber, department, contactEmail, null, null);
    }

    public RegisterParticipantRequest(
            String name, String regNumber, String department, String contactEmail, AccountKind participantType) {
        this(name, regNumber, department, contactEmail, participantType, null);
    }
}
