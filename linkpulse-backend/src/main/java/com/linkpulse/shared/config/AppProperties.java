package com.linkpulse.shared.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Application settings, read from {@code app.*} properties, which in turn come
 * from environment variables (APP_BASE_URL, SHORT_BASE_URL, JWT_SECRET).
 * Startup fails fast when a value is missing or malformed.
 *
 * @param baseUrl      public URL of the web app / API, e.g. https://app.linkpulse.com
 * @param shortBaseUrl URL put in front of short codes, e.g. https://lnkp.ls
 * @param jwtSecret    HMAC secret for access tokens (used from Phase 1); blank is
 *                     allowed only outside prod, and when set it must be 32+ chars
 */
@ConfigurationProperties(prefix = "app")
public record AppProperties(String baseUrl, String shortBaseUrl, String jwtSecret) {

    private static final int MIN_JWT_SECRET_LENGTH = 32;

    public AppProperties {
        baseUrl = requireUrl("app.base-url (APP_BASE_URL)", baseUrl);
        shortBaseUrl = requireUrl("app.short-base-url (SHORT_BASE_URL)", shortBaseUrl);

        if (jwtSecret != null) {
            rejectUnresolved("app.jwt-secret (JWT_SECRET)", jwtSecret);
            if (!jwtSecret.isBlank() && jwtSecret.length() < MIN_JWT_SECRET_LENGTH) {
                throw new IllegalStateException(
                        "app.jwt-secret (JWT_SECRET) must be at least " + MIN_JWT_SECRET_LENGTH + " characters");
            }
        }
    }

    /** Full short link for a code, e.g. https://lnkp.ls/abc123. */
    public String shortLinkFor(String shortCode) {
        return shortBaseUrl + "/" + shortCode;
    }

    private static String requireUrl(String name, String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " must be set");
        }
        rejectUnresolved(name, value);
        if (!value.startsWith("http://") && !value.startsWith("https://")) {
            throw new IllegalStateException(name + " must start with http:// or https://, got: " + value);
        }
        // Stored without a trailing slash so callers can append "/<path>".
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    /** A "${VAR}" left in the value means the environment variable was not set. */
    private static void rejectUnresolved(String name, String value) {
        if (value.contains("${")) {
            throw new IllegalStateException(name + " must be set; the environment variable is missing");
        }
    }
}
