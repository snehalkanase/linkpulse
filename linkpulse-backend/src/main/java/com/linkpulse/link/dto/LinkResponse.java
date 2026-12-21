package com.linkpulse.link.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LinkResponse {
    private UUID id;
    private String shortCode;
    private String shortUrl;
    private String originalUrl;
    private String title;
    private Boolean isActive;
    private Instant expiresAt;
    private Instant createdAt;
    private Long totalClicks;
}
