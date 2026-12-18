package com.linkpulse.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UpdateLinkRequest {
    private String originalUrl;
    private String title;
    private Boolean isActive;
    private Instant expiresAt;
}
