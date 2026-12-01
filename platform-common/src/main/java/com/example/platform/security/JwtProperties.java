package com.example.platform.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * How a service checks tokens. user-service signs them with its RSA private key; every other
 * service only needs the public half, so a leak there can't be used to forge a login.
 *
 * @param jwkSetUri where to fetch user-service's public keys, e.g.
 *                  http://user-service:8081/.well-known/jwks.json (normal setup)
 * @param publicKey the public key as PEM instead (tests, or no network path to user-service)
 * @param ttl       how long tokens live; only used by user-service
 */
@ConfigurationProperties("banking.jwt")
public record JwtProperties(String jwkSetUri, String publicKey, Duration ttl) {

    public JwtProperties {
        if (ttl == null) {
            ttl = Duration.ofMinutes(15);
        }
    }

    boolean hasPublicKey() {
        return publicKey != null && !publicKey.isBlank();
    }

    boolean hasJwkSetUri() {
        return jwkSetUri != null && !jwkSetUri.isBlank();
    }
}
