package com.linkpulse.link.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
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
    /** Optional (null leaves it unchanged), but not blank when sent. */
    @Pattern(regexp = "(?s).*\\S.*", message = "must not be blank")
    @Size(max = 2048)
    private String originalUrl;

    @Size(max = 255)
    private String title;

    private Boolean isActive;

    private Instant expiresAt;
}
