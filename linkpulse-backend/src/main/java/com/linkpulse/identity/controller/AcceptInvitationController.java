package com.linkpulse.identity.controller;

import com.linkpulse.identity.dto.AcceptInvitationRequest;
import com.linkpulse.identity.dto.AcceptInvitationResponse;
import com.linkpulse.identity.service.AcceptedInvitation;
import com.linkpulse.identity.service.AuthService;
import com.linkpulse.identity.service.Session;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/invitations")
@RequiredArgsConstructor
public class AcceptInvitationController {

    private final AuthService authService;

    /** With a login and no body for someone who has an account, without a login for someone who needs one. */
    @PostMapping("/{token}/accept")
    public ResponseEntity<AcceptInvitationResponse> accept(
            @PathVariable String token,
            @AuthenticationPrincipal Jwt accessToken,
            @Valid @RequestBody(required = false) AcceptInvitationRequest newAccount,
            @RequestHeader(value = HttpHeaders.USER_AGENT, required = false) String userAgent) {
        UUID callerId = accessToken == null ? null : UUID.fromString(accessToken.getSubject());
        AcceptedInvitation accepted = authService.acceptInvitation(token, callerId, newAccount, userAgent);

        Session session = accepted.session();
        if (session == null) {
            return ResponseEntity.ok(new AcceptInvitationResponse(accepted.workspace(), null));
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, AuthController.refreshCookie(session))
                .body(new AcceptInvitationResponse(accepted.workspace(), session.response()));
    }
}
