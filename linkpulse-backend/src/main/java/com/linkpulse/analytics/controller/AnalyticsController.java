package com.linkpulse.analytics.controller;

import com.linkpulse.analytics.dto.LinkAnalyticsDTO;
import com.linkpulse.analytics.service.AnalyticsService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/links")
@RequiredArgsConstructor
@CrossOrigin(origins = "*")
public class AnalyticsController {

    private final AnalyticsService analyticsService;

    @GetMapping("/{id}/analytics")
    public ResponseEntity<LinkAnalyticsDTO> getAnalytics(@PathVariable UUID id) {
        LinkAnalyticsDTO analytics = analyticsService.getAnalyticsForLink(id);
        return ResponseEntity.ok(analytics);
    }
}
