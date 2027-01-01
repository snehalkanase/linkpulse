package com.linkpulse.identity.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** @param token from the link in the email */
public record VerifyEmailRequest(@NotBlank @Size(max = 255) String token) {

    /** Without the token, which must not end up in a log. */
    @Override
    public String toString() {
        return "VerifyEmailRequest[]";
    }
}
