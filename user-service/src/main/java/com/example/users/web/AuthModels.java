package com.example.users.web;

import com.example.platform.security.Role;
import com.example.users.model.User;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

/** Request and response shapes for /api/auth. */
public final class AuthModels {

    private AuthModels() {
    }

    public record CredentialsRequest(@NotBlank @Size(max = 50) String username,
                                     @NotBlank @Size(max = 72) String password) {
    }

    public record UserResponse(UUID id, String username, Role role) {
        static UserResponse from(User u) {
            return new UserResponse(u.id(), u.username(), u.role());
        }
    }

    /** Send token back as "Authorization: Bearer <token>" until expiresAt. */
    public record LoginResponse(String token, Instant expiresAt, UserResponse user) {
    }
}
