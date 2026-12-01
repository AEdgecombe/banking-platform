package com.example.users.model;

import com.example.platform.security.Role;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

/** A login. passwordHash is BCrypt; the plain password never leaves the service layer. */
public record User(UUID id, String username, String passwordHash, Role role, Instant createdAt) {

    public User {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(username, "username");
        Objects.requireNonNull(passwordHash, "passwordHash");
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(createdAt, "createdAt");
    }

    public static User create(String username, String passwordHash, Role role, Instant now) {
        return new User(UUID.randomUUID(), username, passwordHash, role, now.truncatedTo(ChronoUnit.MICROS));
    }
}
