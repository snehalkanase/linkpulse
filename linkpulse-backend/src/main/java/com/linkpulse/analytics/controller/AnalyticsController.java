package com.linkpulse.analytics.controller;

import com.linkpulse.analytics.dto.LinkAnalyticsDTO;
import com.linkpulse.analytics.service.AnalyticsService;
import com.linkpulse.tenancy.service.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/links")
@RequiredArgsConstructor
public class AnalyticsController {

    private final AnalyticsService analyticsService;

    @GetMapping("/{id}/analytics")
    @PreAuthorize("@policy.allows(#tenant, 'VIEW_LINKS')")
    public ResponseEntity<LinkAnalyticsDTO> getAnalytics(@PathVariable UUID id, TenantContext tenant) {
        LinkAnalyticsDTO analytics = analyticsService.getAnalyticsForLink(id, tenant);
        return ResponseEntity.ok(analytics);
    }
}
