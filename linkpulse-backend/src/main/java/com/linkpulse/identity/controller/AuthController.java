package com.linkpulse.identity.controller;

import com.linkpulse.identity.dto.AuthDTOs.AuthResponse;
import com.linkpulse.identity.dto.AuthDTOs.LoginRequest;
import com.linkpulse.identity.dto.AuthDTOs.RegisterRequest;
import com.linkpulse.identity.dto.ConfirmPasswordResetRequest;
import com.linkpulse.identity.dto.PasswordResetRequest;
import com.linkpulse.identity.dto.VerifyEmailRequest;
import com.linkpulse.identity.service.AuthRateLimiter;
import com.linkpulse.identity.service.AuthService;
import com.linkpulse.identity.service.EmailVerificationService;
import com.linkpulse.identity.service.PasswordResetService;
import com.linkpulse.identity.service.RefreshTokenService;
import com.linkpulse.identity.service.Session;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;

@RestController
@RequestMapping(AuthController.PATH)
@RequiredArgsConstructor
public class AuthController {

    static final String PATH = "/api/v1/auth";
    static final String REFRESH_COOKIE = "refresh_token";

    private final AuthService authService;
    private final RefreshTokenService refreshTokenService;
    private final EmailVerificationService emailVerificationService;
    private final PasswordResetService passwordResetService;
    private final AuthRateLimiter rateLimiter;

    @PostMapping("/register")
    public ResponseEntity<AuthResponse> register(
            @Valid @RequestBody RegisterRequest request,
            @RequestHeader(value = HttpHeaders.USER_AGENT, required = false) String userAgent,
            HttpServletRequest http) {
        rateLimiter.check("register", http.getRemoteAddr(), request.getEmail());
        return respond(HttpStatus.CREATED, authService.register(request, userAgent));
    }

    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(
            @Valid @RequestBody LoginRequest request,
            @RequestHeader(value = HttpHeaders.USER_AGENT, required = false) String userAgent,
            HttpServletRequest http) {
        rateLimiter.check("login", http.getRemoteAddr(), request.getEmail());
        return respond(HttpStatus.OK, authService.login(request, userAgent));
    }

    /** Uses only the cookie. A missing one gets the same 401 as an unknown token. */
    @PostMapping("/refresh")
    public ResponseEntity<AuthResponse> refresh(
            @CookieValue(value = REFRESH_COOKIE, defaultValue = "") String refreshToken,
            @RequestHeader(value = HttpHeaders.USER_AGENT, required = false) String userAgent) {
        return respond(HttpStatus.OK, authService.refresh(refreshToken, userAgent));
    }

    /** Always succeeds: without a session, the user is already logged out. */
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@CookieValue(value = REFRESH_COOKIE, defaultValue = "") String refreshToken) {
        refreshTokenService.endSession(refreshToken);
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, refreshCookie("", Duration.ZERO)) // tells the browser to delete it
                .build();
    }

    /** Confirms the email address a token was sent to. Not rate-limited, because tokens can't be guessed. */
    @PostMapping("/verify-email")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void verifyEmail(@Valid @RequestBody VerifyEmailRequest request) {
        emailVerificationService.verify(request.token());
    }

    /** The answer is always the same, so that nobody can find out who has an account. */
    @PostMapping("/password-reset")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void requestPasswordReset(@Valid @RequestBody PasswordResetRequest request, HttpServletRequest http) {
        rateLimiter.check("password reset", http.getRemoteAddr(), request.email());
        passwordResetService.requestLink(request.email());
    }

    /** Sets a new password and logs the user out everywhere. Not rate-limited, because tokens can't be guessed. */
    @PostMapping("/password-reset/confirm")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resetPassword(@Valid @RequestBody ConfirmPasswordResetRequest request) {
        passwordResetService.reset(request.token(), request.password());
    }

    private static ResponseEntity<AuthResponse> respond(HttpStatus status, Session session) {
        return ResponseEntity.status(status)
                .header(HttpHeaders.SET_COOKIE, refreshCookie(session))
                .body(session.response());
    }

    static String refreshCookie(Session session) {
        return refreshCookie(session.refreshToken(), RefreshTokenService.REFRESH_TOKEN_LIFETIME);
    }

    /**
     * Page scripts can't read the cookie, other sites can't make the browser send it, and the
     * browser sends it only to the auth endpoints.
     */
    private static String refreshCookie(String value, Duration maxAge) {
        return ResponseCookie.from(REFRESH_COOKIE, value)
                .httpOnly(true)
                .secure(true)
                .sameSite("Strict")
                .path(PATH)
                .maxAge(maxAge)
                .build()
                .toString();
    }
}
