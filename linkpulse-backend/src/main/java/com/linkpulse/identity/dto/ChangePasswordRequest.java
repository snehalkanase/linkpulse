package com.linkpulse.identity.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** The current password has no minimum length, because that rule applies only to new ones. */
public record ChangePasswordRequest(
        @NotBlank @Size(max = 128) String currentPassword,
        @NotBlank @Size(min = 8, max = 128) String newPassword) {

    /** Without the passwords, which must not end up in a log. */
    @Override
    public String toString() {
        return "ChangePasswordRequest[]";
    }
}
