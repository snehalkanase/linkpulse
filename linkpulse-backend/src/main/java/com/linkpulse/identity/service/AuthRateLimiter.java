package com.linkpulse.identity.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.linkpulse.shared.exception.TooManyRequestsException;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Locale;

/**
 * Slows down password guessing (ADR-002), and filling someone's mailbox with our emails. Attempts
 * count per IP address, against one attacker trying many accounts, and per account, against many
 * addresses trying one account.
 *
 * <p>The counts are in this instance's memory, so several instances would each allow the limit.
 */
@Component
public class AuthRateLimiter {

    private static final Duration PERIOD = Duration.ofMinutes(1);

    /** Keeps an attacker who makes up addresses and emails from filling the memory. */
    private static final int MAX_BUCKETS = 100_000;

    private final int attemptsPerMinute;

    /** A bucket nobody used for a whole period is full again, so it can be forgotten. */
    private final Cache<String, Bucket> buckets = Caffeine.newBuilder()
            .maximumSize(MAX_BUCKETS)
            .expireAfterAccess(PERIOD)
            .build();

    public AuthRateLimiter(@Value("${app.auth-attempts-per-minute}") int attemptsPerMinute) {
        this.attemptsPerMinute = attemptsPerMinute;
    }

    /**
     * @param action  what is attempted, such as "login"; each action has its own limit
     * @param account the email address, or the user id of someone who is logged in
     */
    public void check(String action, String ip, String account) {
        countAttempt(action + " ip " + ip);
        countAttempt(action + " account " + account.trim().toLowerCase(Locale.ROOT));
    }

    private void countAttempt(String key) {
        ConsumptionProbe attempt = buckets.get(key, k -> newBucket()).tryConsumeAndReturnRemaining(1);
        if (!attempt.isConsumed()) {
            throw new TooManyRequestsException("Too many attempts. Please try again later.",
                    Duration.ofNanos(attempt.getNanosToWaitForRefill()));
        }
    }

    private Bucket newBucket() {
        return Bucket.builder()
                .addLimit(limit -> limit.capacity(attemptsPerMinute).refillGreedy(attemptsPerMinute, PERIOD))
                .build();
    }
}
