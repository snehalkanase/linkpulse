package com.linkpulse.identity.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** The new account of someone who doesn't have one yet. Its email address is the invited one. */
public record AcceptInvitationRequest(
        @NotBlank @Size(max = 255) String name,
        @NotBlank @Size(min = 8, max = 128) String password) {
}
