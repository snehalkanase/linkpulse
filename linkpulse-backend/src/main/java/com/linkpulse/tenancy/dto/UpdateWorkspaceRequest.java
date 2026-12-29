package com.linkpulse.tenancy.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Both are optional: null leaves the value unchanged. */
public record UpdateWorkspaceRequest(
        @Pattern(regexp = "(?s).*\\S.*", message = "must not be blank") @Size(max = 255) String name,
        @Pattern(regexp = CreateWorkspaceRequest.SLUG, message = CreateWorkspaceRequest.SLUG_MESSAGE) String slug) {
}
