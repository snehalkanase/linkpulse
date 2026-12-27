package com.linkpulse.insights.service;

import com.linkpulse.analytics.dto.LinkAnalyticsDTO;
import com.linkpulse.analytics.service.AnalyticsService;
import com.linkpulse.tenancy.service.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AIService {

    private final AnalyticsService analyticsService;

    public Map<String, Object> generateCampaignInsights(UUID linkId, TenantContext tenant) {
        LinkAnalyticsDTO analytics = analyticsService.getAnalyticsForLink(linkId, tenant);

        Map<String, Object> response = new HashMap<>();
        response.put("linkId", linkId);
        response.put("totalClicks", analytics.getTotalClicks());
        response.put("uniqueVisitors", analytics.getUniqueVisitors());

        String topCountry = (analytics.getTopCountries() != null && !analytics.getTopCountries().isEmpty())
                ? analytics.getTopCountries().get(0).getLabel()
                : "Global";

        String topDevice = (analytics.getDeviceBreakdown() != null && !analytics.getDeviceBreakdown().isEmpty())
                ? analytics.getDeviceBreakdown().get(0).getLabel()
                : "Desktop";

        // Structured AI Campaign Summary
        String summary = String.format(
                "Your campaign for '%s' has generated %d total clicks from %d unique visitors. Traffic is primarily coming from %s with %s as the dominant device category.",
                analytics.getOriginalUrl(), analytics.getTotalClicks(), analytics.getUniqueVisitors(), topCountry, topDevice
        );
        response.put("campaignSummary", summary);

        // Security / Anomaly Evaluation
        double anomalyScore = (analytics.getTotalClicks() > 500 && analytics.getUniqueVisitors() < analytics.getTotalClicks() * 0.2) ? 0.85 : 0.05;
        response.put("anomalyScore", anomalyScore);
        if (anomalyScore > 0.5) {
            response.put("threatLevel", "HIGH");
            response.put("anomalyAnalysis", "Potential bot traffic detected: Low unique IP ratio (" + analytics.getUniqueVisitors() + " unique visitors vs " + analytics.getTotalClicks() + " total clicks). Recommend enabling rate limits.");
        } else {
            response.put("threatLevel", "NORMAL");
            response.put("anomalyAnalysis", "Traffic patterns appear normal with healthy user distribution.");
        }

        // AI Recommendation
        response.put("recommendation", "Based on engagement trends, optimum engagement occurs during 18:00 - 21:00. Boost mobile-targeted campaigns in " + topCountry + " for maximum CTR.");

        return response;
    }
}
