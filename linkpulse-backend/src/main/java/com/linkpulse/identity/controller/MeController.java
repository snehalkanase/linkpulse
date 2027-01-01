package com.linkpulse.identity.controller;

import com.linkpulse.identity.dto.MeResponse;
import com.linkpulse.identity.service.AuthRateLimiter;
import com.linkpulse.identity.service.EmailVerificationService;
import com.linkpulse.identity.service.MeService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/me")
@RequiredArgsConstructor
public class MeController {

    private final MeService meService;
    private final EmailVerificationService emailVerificationService;
    private final AuthRateLimiter rateLimiter;

    @GetMapping
    public MeResponse me(@AuthenticationPrincipal Jwt accessToken) {
        return meService.describe(UUID.fromString(accessToken.getSubject()));
    }

    /** Sends the verification email again, to someone who lost it or whose link has expired. */
    @PostMapping("/verification-email")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void sendVerificationEmail(@AuthenticationPrincipal Jwt accessToken, HttpServletRequest http) {
        rateLimiter.check("verification email", http.getRemoteAddr(), accessToken.getSubject());
        emailVerificationService.sendLink(UUID.fromString(accessToken.getSubject()));
    }
}
