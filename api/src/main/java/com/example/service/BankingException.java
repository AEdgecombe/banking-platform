package com.example.service;

import com.example.platform.web.ServiceException;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Rule violations the caller can fix. Each has a stable code that ends up in the JSON error
 * body, so clients branch on the code, never on the message text.
 */
public abstract sealed class BankingException extends ServiceException {

    protected BankingException(HttpStatus status, String code, String field, String message) {
        super(status, code, field, message);
    }

    public static final class AccountNotFound extends BankingException {
        public AccountNotFound(UUID id) {
            super(HttpStatus.NOT_FOUND, "ACCOUNT_NOT_FOUND", null, "Account " + id + " does not exist");
        }
    }

    public static final class InvalidAmount extends BankingException {
        public InvalidAmount(BigDecimal amount) {
            super(HttpStatus.BAD_REQUEST, "INVALID_AMOUNT", "amount",
                    "Amount must be greater than zero with at most 2 decimal places, got " + amount);
        }
    }

    public static final class InsufficientFunds extends BankingException {
        public InsufficientFunds(UUID accountId) {
            super(HttpStatus.UNPROCESSABLE_ENTITY, "INSUFFICIENT_FUNDS", "amount", "Account " + accountId + " has insufficient funds");
        }
    }

    public static final class UsernameTaken extends BankingException {
        public UsernameTaken(String username) {
            super(HttpStatus.CONFLICT, "USERNAME_TAKEN", "username", "Username " + username + " is already taken");
        }
    }

    /** Same message for an unknown user and a wrong password, so logins can't probe usernames. */
    public static final class InvalidCredentials extends BankingException {
        public InvalidCredentials() {
            super(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", null, "Username or password is wrong");
        }
    }

    public static final class InvalidRequest extends BankingException {
        public InvalidRequest(String field, String message) {
            super(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", field, message);
        }
    }
}
