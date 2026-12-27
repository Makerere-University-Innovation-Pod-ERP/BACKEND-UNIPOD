package org.unipod.unipoderpbackend.dto.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record ResetPasswordRequest(
        @NotBlank @Email @Size(max = 254) String email,
        @NotBlank @Pattern(regexp = "\\s*\\d{6}\\s*", message = "must be the 6-digit code from the email") String code,
        @NotBlank @Size(min = 12, max = 72) String newPassword
) {
}
