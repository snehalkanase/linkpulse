package com.linkpulse.identity.controller;

import com.linkpulse.identity.dto.MeResponse;
import com.linkpulse.identity.service.MeService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/me")
@RequiredArgsConstructor
public class MeController {

    private final MeService meService;

    @GetMapping
    public MeResponse me(@AuthenticationPrincipal Jwt accessToken) {
        return meService.describe(UUID.fromString(accessToken.getSubject()));
    }
}
