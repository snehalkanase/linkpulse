package com.linkpulse.identity.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * @param token    from the link in the email
 * @param password the new one
 */
public record ConfirmPasswordResetRequest(
        @NotBlank @Size(max = 255) String token,
        @NotBlank @Size(min = 8, max = 128) String password) {

    /** Without the token and the password, which must not end up in a log. */
    @Override
    public String toString() {
        return "ConfirmPasswordResetRequest[]";
    }
}
