package com.linkpulse.controller;

import com.linkpulse.service.AIService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/ai")
@RequiredArgsConstructor
@CrossOrigin(origins = "*")
public class AIController {

    private final AIService aiService;

    @GetMapping("/links/{id}/summary")
    public ResponseEntity<Map<String, Object>> getCampaignInsights(@PathVariable UUID id) {
        Map<String, Object> insights = aiService.generateCampaignInsights(id);
        return ResponseEntity.ok(insights);
    }
}
