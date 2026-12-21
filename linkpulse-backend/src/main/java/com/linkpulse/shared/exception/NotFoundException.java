package com.linkpulse.shared.exception;

import org.springframework.http.HttpStatus;

/** 404: the resource does not exist (or belongs to another tenant). */
public class NotFoundException extends ApiException {

    public NotFoundException(String message) {
        super(HttpStatus.NOT_FOUND, message);
    }
}
