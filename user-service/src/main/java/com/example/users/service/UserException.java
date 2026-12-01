package com.example.users.service;

import com.example.platform.web.ServiceException;
import org.springframework.http.HttpStatus;

/** Errors the user service returns. Each has a stable code for clients to branch on. */
public abstract sealed class UserException extends ServiceException {

    protected UserException(HttpStatus status, String code, String field, String message) {
        super(status, code, field, message);
    }

    public static final class UsernameTaken extends UserException {
        public UsernameTaken(String username) {
            super(HttpStatus.CONFLICT, "USERNAME_TAKEN", "username", "Username " + username + " is already taken");
        }
    }

    /** Same message for an unknown user and a wrong password, so logins can't probe usernames. */
    public static final class InvalidCredentials extends UserException {
        public InvalidCredentials() {
            super(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", null, "Username or password is wrong");
        }
    }

    public static final class InvalidRequest extends UserException {
        public InvalidRequest(String field, String message) {
            super(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", field, message);
        }
    }
}
