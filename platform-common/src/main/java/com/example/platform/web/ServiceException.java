package com.example.platform.web;

import org.springframework.http.HttpStatus;

/**
 * A rule violation the caller can fix. Each service extends this with its own errors; the
 * shared handler turns any of them into an ErrorResponse with the status given here, so
 * clients branch on the stable code, never on the message text.
 */
public abstract class ServiceException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final String field;

    protected ServiceException(HttpStatus status, String code, String field, String message) {
        super(message);
        this.status = status;
        this.code = code;
        this.field = field;
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }

    /** The request field at fault, or null if it is not about one field. */
    public String field() {
        return field;
    }
}
