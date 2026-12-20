package com.linkpulse.controller;

import com.linkpulse.entities.Link;
import com.linkpulse.exception.GoneException;
import com.linkpulse.service.AnalyticsService;
import com.linkpulse.service.LinkService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

@RestController
@RequiredArgsConstructor
public class RedirectController {

    private final LinkService linkService;
    private final AnalyticsService analyticsService;

    @GetMapping("/{shortCode}")
    public ResponseEntity<Void> redirect(@PathVariable String shortCode, HttpServletRequest request) {
        // Unknown code -> NotFoundException (404), handled by GlobalExceptionHandler.
        Link link = linkService.getLinkEntityByShortCode(shortCode);

        if (!Boolean.TRUE.equals(link.getIsActive())) {
            throw new GoneException("This link has been disabled.");
        }
        if (link.getExpiresAt() != null && link.getExpiresAt().isBefore(Instant.now())) {
            throw new GoneException("This link has expired.");
        }

        // Extract client metadata
        String ip = request.getHeader("X-Forwarded-For");
        if (ip == null || ip.isBlank()) {
            ip = request.getRemoteAddr();
        }
        String userAgent = request.getHeader("User-Agent");
        String referrer = request.getHeader("Referer");

        String browser = parseBrowser(userAgent);
        String device = parseDevice(userAgent);

        // Record click asynchronously or directly
        analyticsService.recordClick(link, ip, "United States", "New York", device, browser, referrer);

        HttpHeaders headers = new HttpHeaders();
        headers.add(HttpHeaders.LOCATION, link.getOriginalUrl());
        return new ResponseEntity<>(headers, HttpStatus.FOUND); // 302 Found Redirect
    }

    private String parseBrowser(String ua) {
        if (ua == null) return "Unknown";
        if (ua.contains("Chrome")) return "Chrome";
        if (ua.contains("Safari") && !ua.contains("Chrome")) return "Safari";
        if (ua.contains("Firefox")) return "Firefox";
        if (ua.contains("Edg")) return "Edge";
        return "Other";
    }

    private String parseDevice(String ua) {
        if (ua == null) return "Desktop";
        if (ua.contains("Mobile") || ua.contains("Android") || ua.contains("iPhone")) return "Mobile";
        if (ua.contains("Tablet") || ua.contains("iPad")) return "Tablet";
        return "Desktop";
    }
}
