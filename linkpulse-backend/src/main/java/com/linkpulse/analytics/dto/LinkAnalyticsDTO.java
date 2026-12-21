package com.linkpulse.analytics.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LinkAnalyticsDTO {
    private UUID linkId;
    private String shortUrl;
    private String originalUrl;
    private Long totalClicks;
    private Long uniqueVisitors;
    private List<ClickStatsDTO> topCountries;
    private List<ClickStatsDTO> deviceBreakdown;
    private List<ClickStatsDTO> browserBreakdown;
    private List<ClickStatsDTO> referrerBreakdown;
    private List<ClickStatsDTO> clicksOverTime;
}
