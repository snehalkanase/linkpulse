package com.linkpulse.redirect.controller;

import com.linkpulse.analytics.service.AnalyticsService;
import com.linkpulse.link.entity.Link;
import com.linkpulse.link.service.LinkService;
import com.linkpulse.redirect.service.UserAgentParser;
import com.linkpulse.shared.exception.GoneException;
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

        // Extract client metadata. Never read X-Forwarded-For here: Tomcat already resolved
        // the client address from it, and only for trusted proxies (server.forward-headers-strategy).
        String ip = request.getRemoteAddr();
        String userAgent = request.getHeader("User-Agent");
        String referrer = request.getHeader("Referer");

        String browser = UserAgentParser.browser(userAgent);
        String device = parseDevice(userAgent);

        // Record click asynchronously or directly
        analyticsService.recordClick(link, ip, "United States", "New York", device, browser, referrer);

        HttpHeaders headers = new HttpHeaders();
        headers.add(HttpHeaders.LOCATION, link.getOriginalUrl());
        return new ResponseEntity<>(headers, HttpStatus.FOUND); // 302 Found Redirect
    }

    private String parseDevice(String ua) {
        if (ua == null) return "Desktop";
        if (ua.contains("Mobile") || ua.contains("Android") || ua.contains("iPhone")) return "Mobile";
        if (ua.contains("Tablet") || ua.contains("iPad")) return "Tablet";
        return "Desktop";
    }
}
