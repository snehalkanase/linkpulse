package com.linkpulse.shared.exception;

import org.springframework.http.HttpStatus;

/** 400: the request is malformed or fails a business rule. */
public class BadRequestException extends ApiException {

    public BadRequestException(String message) {
        super(HttpStatus.BAD_REQUEST, message);
    }
}
