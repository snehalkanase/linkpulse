package com.linkpulse.shared.exception;

import org.springframework.http.HttpStatus;

/** 410: the resource existed but is no longer available, e.g. an expired link. */
public class GoneException extends ApiException {

    public GoneException(String message) {
        super(HttpStatus.GONE, message);
    }
}
