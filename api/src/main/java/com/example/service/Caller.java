package com.example.service;

import com.example.model.Role;

import java.util.Objects;
import java.util.UUID;

/** The logged-in user making a request, taken from their token. */
public record Caller(UUID userId, Role role) {

    public Caller {
        Objects.requireNonNull(userId, "userId");
        Objects.requireNonNull(role, "role");
    }

    public boolean isAdmin() {
        return role == Role.ADMIN;
    }
}
