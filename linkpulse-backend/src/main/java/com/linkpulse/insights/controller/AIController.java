package com.linkpulse.insights.controller;

import com.linkpulse.insights.service.AIService;
import com.linkpulse.tenancy.service.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/ai")
@RequiredArgsConstructor
public class AIController {

    private final AIService aiService;

    @GetMapping("/links/{id}/summary")
    @PreAuthorize("@policy.allows(#tenant, 'VIEW_LINKS')")
    public ResponseEntity<Map<String, Object>> getCampaignInsights(@PathVariable UUID id, TenantContext tenant) {
        Map<String, Object> insights = aiService.generateCampaignInsights(id, tenant);
        return ResponseEntity.ok(insights);
    }
}
