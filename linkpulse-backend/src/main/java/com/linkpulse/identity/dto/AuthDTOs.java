package com.linkpulse.identity.dto;

import com.linkpulse.identity.entity.Role;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;


public class AuthDTOs {

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RegisterRequest {
        @NotBlank
        @Email
        @Size(max = 255)
        private String email;

        @NotBlank
        @Size(min = 8, max = 128)
        private String password;

        @NotBlank
        @Size(max = 255)
        private String name;

        @NotBlank
        @Size(max = 50)
        private String organizationCode;

        @NotNull
        private Role role;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class LoginRequest {
        @NotBlank
        @Email
        @Size(max = 255)
        private String email;

        // No minimum: the length rule applies to new passwords, not to existing accounts.
        @NotBlank
        @Size(max = 128)
        private String password;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class AuthResponse {
        private String token;
        private UUID userId;
        private String email;
        private String name;
        private Role role;
        private UUID organizationId;
        private String organizationName;
    }
}
