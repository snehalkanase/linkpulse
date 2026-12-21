package com.linkpulse.shared.exception;

import org.springframework.http.HttpStatus;

/** 409: clashes with existing data, e.g. a taken alias or email. */
public class ConflictException extends ApiException {

    public ConflictException(String message) {
        super(HttpStatus.CONFLICT, message);
    }
}
