package com.linkpulse.tenancy.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateWorkspaceRequest(
        @NotBlank @Size(max = 255) String name,
        @NotNull @Pattern(regexp = SLUG, message = SLUG_MESSAGE) String slug) {

    /** The length comes first, so that a very long value is refused without matching all of it. */
    static final String SLUG = "(?=.{1,63}\\z)[a-z0-9]+(?:-[a-z0-9]+)*";
    static final String SLUG_MESSAGE =
            "must be 1 to 63 lower-case letters and digits, with single hyphens between words";
}
