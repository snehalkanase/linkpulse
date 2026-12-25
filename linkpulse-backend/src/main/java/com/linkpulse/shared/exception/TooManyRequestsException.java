package com.linkpulse.shared.exception;

import org.springframework.http.HttpStatus;

import java.time.Duration;

/** 429: a rate limit was reached. The response says in Retry-After when to try again. */
public class TooManyRequestsException extends ApiException {

    private final Duration retryAfter;

    public TooManyRequestsException(String message, Duration retryAfter) {
        super(HttpStatus.TOO_MANY_REQUESTS, message);
        this.retryAfter = retryAfter;
    }

    /** Whole seconds, rounded up: a client that waits this long isn't too early. */
    public long getRetryAfterSeconds() {
        return retryAfter.plusSeconds(1).minusNanos(1).toSeconds();
    }
}
