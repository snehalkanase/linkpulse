package com.linkpulse.shared.exception;

import org.springframework.http.HttpStatus;

/**
 * Base for errors that map to a specific HTTP status. Throw a subclass from the
 * service layer; {@link GlobalExceptionHandler} turns it into an RFC 9457
 * problem response. The message is shown to the client, so keep it free of
 * internal details.
 */
public abstract class ApiException extends RuntimeException {

    private final HttpStatus status;

    protected ApiException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
