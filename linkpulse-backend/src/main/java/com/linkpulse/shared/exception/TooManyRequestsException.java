package com.linkpulse.shared.exception;

import org.springframework.http.HttpStatus;

/** 429: a rate limit was hit. */
public class TooManyRequestsException extends ApiException {

    public TooManyRequestsException(String message) {
        super(HttpStatus.TOO_MANY_REQUESTS, message);
    }
}
