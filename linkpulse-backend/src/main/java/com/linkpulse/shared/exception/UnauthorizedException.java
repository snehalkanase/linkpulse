package com.linkpulse.shared.exception;

import org.springframework.http.HttpStatus;

/** 401: not logged in, or the credentials are wrong. */
public class UnauthorizedException extends ApiException {

    public UnauthorizedException(String message) {
        super(HttpStatus.UNAUTHORIZED, message);
    }
}
