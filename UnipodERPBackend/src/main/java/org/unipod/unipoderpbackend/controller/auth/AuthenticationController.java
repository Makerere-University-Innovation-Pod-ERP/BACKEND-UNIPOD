package org.unipod.unipoderpbackend.controller.auth;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.unipod.unipoderpbackend.dto.auth.ChangePasswordRequest;
import org.unipod.unipoderpbackend.dto.auth.ForgotPasswordRequest;
import org.unipod.unipoderpbackend.dto.auth.ResetPasswordRequest;
import jakarta.servlet.http.HttpServletRequest;
import org.unipod.unipoderpbackend.service.auth.PasswordResetCodeService;
import org.unipod.unipoderpbackend.service.auth.RequestLimiter;
import org.unipod.unipoderpbackend.dto.auth.LoginRequest;
import org.unipod.unipoderpbackend.dto.auth.LoginResponse;
import org.unipod.unipoderpbackend.dto.auth.RefreshTokenRequest;
import org.unipod.unipoderpbackend.dto.auth.SetPasswordRequest;
import org.unipod.unipoderpbackend.service.auth.AuthenticationService;
import org.unipod.unipoderpbackend.service.auth.SessionService;

@RestController
@RequestMapping("/auth")
public class AuthenticationController {
    private final AuthenticationService authentication;
    private final SessionService sessions;
    private static final int RESET_ATTEMPTS = 5;
    private static final java.time.Duration RESET_WINDOW = java.time.Duration.ofMinutes(15);

    private final PasswordResetCodeService resetCodes;
    private final RequestLimiter limiter;

    public AuthenticationController(
            AuthenticationService authentication,
            SessionService sessions,
            PasswordResetCodeService resetCodes,
            RequestLimiter limiter
    ) {
        this.authentication = authentication;
        this.sessions = sessions;
        this.resetCodes = resetCodes;
        this.limiter = limiter;
    }

    @PostMapping("/login")
    @ResponseStatus(HttpStatus.OK)
    public LoginResponse login(@Valid @RequestBody LoginRequest request) {
        return sessions.login(request);
    }

    @PostMapping("/change-password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("isAuthenticated()")
    public void changePassword(
            @Valid @RequestBody ChangePasswordRequest request,
            Authentication authentication
    ) {
        sessions.endAllSessions(this.authentication.changePassword(authentication.getName(), request));
    }

    @PostMapping("/set-password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void setPassword(@Valid @RequestBody SetPasswordRequest request) {
        sessions.endAllSessions(authentication.setPassword(request));
    }

    @PostMapping("/refresh")
    @ResponseStatus(HttpStatus.OK)
    public LoginResponse refresh(@Valid @RequestBody RefreshTokenRequest request) {
        return sessions.refresh(request.refreshToken());
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@Valid @RequestBody RefreshTokenRequest request) {
        sessions.logout(request.refreshToken());
    }

    @PostMapping("/forgot-password")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void forgotPassword(@Valid @RequestBody ForgotPasswordRequest request, HttpServletRequest http) {
        String email = request.email().trim().toLowerCase(java.util.Locale.ROOT);
        limiter.check("forgot:ip:" + http.getRemoteAddr(), RESET_ATTEMPTS, RESET_WINDOW);
        limiter.check("forgot:email:" + email, RESET_ATTEMPTS, RESET_WINDOW);
        resetCodes.request(email);
    }

    @PostMapping("/reset-password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resetPassword(@Valid @RequestBody ResetPasswordRequest request, HttpServletRequest http) {
        limiter.check("reset:ip:" + http.getRemoteAddr(), RESET_ATTEMPTS, RESET_WINDOW);
        resetCodes.reset(request);
    }
}
