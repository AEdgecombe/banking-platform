package com.example.platform.security;

import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.JWKSet;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Test helper shared through platform-common's test-jar: a throwaway RSA key pair and tokens
 * shaped exactly like user-service's. Point a service at it with
 * banking.jwt.public-key = TestTokens.publicKeyPem().
 */
public final class TestTokens {

    private static final RSAPublicKey PUBLIC;
    private static final NimbusJwtEncoder ENCODER;

    static {
        try {
            var generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            var pair = generator.generateKeyPair();
            PUBLIC = (RSAPublicKey) pair.getPublic();
            var jwk = new RSAKey.Builder(PUBLIC).privateKey((RSAPrivateKey) pair.getPrivate())
                    .keyID("test").build();
            ENCODER = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(jwk)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private TestTokens() {
    }

    public static String publicKeyPem() {
        return PemKeys.toPem(PUBLIC);
    }

    public static String token(Caller caller) {
        return token(caller, Duration.ofMinutes(15));
    }

    public static String token(Caller caller, Duration ttl) {
        var now = Instant.now();
        var claims = JwtClaimsSet.builder()
                .issuer(ResourceServerConfig.ISSUER)
                .subject(caller.userId().toString())
                .issuedAt(now)
                .expiresAt(now.plus(ttl))
                .claim(ResourceServerConfig.ROLE_CLAIM, caller.role().name())
                .build();
        var header = JwsHeader.with(SignatureAlgorithm.RS256).keyId("test").build();
        return ENCODER.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    public static Caller newCustomer() {
        return new Caller(UUID.randomUUID(), Role.CUSTOMER);
    }

    public static Caller newAdmin() {
        return new Caller(UUID.randomUUID(), Role.ADMIN);
    }
}
