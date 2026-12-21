package com.linkpulse.link.dto;

import jakarta.validation.constraints.NotBlank;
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
public class CreateLinkRequest {
    @NotBlank
    @Size(max = 2048)
    private String originalUrl;

    /** Optional; blank means a code is generated. */
    @Size(max = 50)
    private String customAlias;

    @Size(max = 255)
    private String title;

    private Instant expiresAt;
}
