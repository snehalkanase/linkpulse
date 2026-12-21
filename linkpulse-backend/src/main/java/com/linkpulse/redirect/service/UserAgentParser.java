package com.linkpulse.redirect.service;

/**
 * Simple user-agent classification for click analytics.
 * To be replaced by a full user-agent library in Phase 3 (D35.3).
 */
public final class UserAgentParser {

    private UserAgentParser() {
    }

    /**
     * Browser name. Chromium-based browsers (Edge, Opera, Samsung Internet) also
     * contain "Chrome", and almost every browser contains "Safari", so the more
     * specific tokens are checked first and Safari last.
     */
    public static String browser(String ua) {
        if (ua == null || ua.isBlank()) return "Unknown";
        if (containsAny(ua, "Edg/", "EdgA/", "EdgiOS/", "Edge/")) return "Edge";
        if (containsAny(ua, "OPR/", "OPiOS/", "Opera")) return "Opera";
        if (ua.contains("SamsungBrowser/")) return "Samsung Internet";
        if (containsAny(ua, "Firefox/", "FxiOS/")) return "Firefox";
        if (containsAny(ua, "Chrome/", "CriOS/")) return "Chrome";
        if (ua.contains("Safari/")) return "Safari";
        return "Other";
    }

    private static boolean containsAny(String ua, String... tokens) {
        for (String token : tokens) {
            if (ua.contains(token)) return true;
        }
        return false;
    }
}
