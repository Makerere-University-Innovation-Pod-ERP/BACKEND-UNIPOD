package org.unipod.unipoderpbackend.repository.auth;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.unipod.unipoderpbackend.model.auth.PasswordResetCode;

public interface PasswordResetCodeRepository extends JpaRepository<PasswordResetCode, UUID> {
}
