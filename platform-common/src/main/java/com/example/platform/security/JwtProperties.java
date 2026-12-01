package com.example.platform.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * banking.jwt.secret signs and checks tokens (HS256). It comes from BANKING_JWT_SECRET and is
 * never committed. The app refuses to start without one rather than fall back to a default.
 */
@ConfigurationProperties("banking.jwt")
public record JwtProperties(String secret, Duration ttl) {

    // HS256 needs a key of at least 256 bits.
    static final int MIN_SECRET_BYTES = 32;

    public JwtProperties {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalStateException(
                    "Set BANKING_JWT_SECRET to a random value of at least " + MIN_SECRET_BYTES + " characters");
        }
        if (ttl == null) {
            ttl = Duration.ofMinutes(15);
        }
    }
}
