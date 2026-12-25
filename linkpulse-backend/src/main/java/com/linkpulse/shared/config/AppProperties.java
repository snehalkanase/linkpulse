package com.linkpulse.shared.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;

/**
 * Application settings, read from {@code app.*} properties, which in turn come
 * from environment variables (APP_BASE_URL, SHORT_BASE_URL, JWT_PRIVATE_KEY).
 * Startup fails fast when a value is missing or malformed.
 *
 * @param baseUrl       public URL of the web app, e.g. https://app.linkpulse.com; the only website
 *                      that may call the API from a browser
 * @param shortBaseUrl  URL put in front of short codes, e.g. https://lnkp.ls
 * @param jwtPrivateKey RSA private key (PEM) that signs access tokens; read by {@link JwtKeyConfig}
 */
@ConfigurationProperties(prefix = "app")
public record AppProperties(String baseUrl, String shortBaseUrl, String jwtPrivateKey) {

    public AppProperties {
        baseUrl = requireUrl("app.base-url (APP_BASE_URL)", baseUrl);
        shortBaseUrl = requireUrl("app.short-base-url (SHORT_BASE_URL)", shortBaseUrl);

        if (jwtPrivateKey != null) {
            rejectUnresolved("app.jwt-private-key (JWT_PRIVATE_KEY)", jwtPrivateKey);
        }
    }

    /** Without the private key, which must not end up in a log. */
    @Override
    public String toString() {
        return "AppProperties[baseUrl=" + baseUrl + ", shortBaseUrl=" + shortBaseUrl + "]";
    }

    /** The web app's address as browsers send it in the Origin header: without a path. */
    public String webOrigin() {
        URI url = URI.create(baseUrl);
        return url.getScheme() + "://" + url.getAuthority();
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
