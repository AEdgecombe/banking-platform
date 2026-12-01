package com.example.users.security;

import com.example.platform.security.JwtProperties;
import com.example.platform.security.ResourceServerConfig;
import com.example.users.model.User;
import com.nimbusds.jose.jwk.RSAKey;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;

@Service
public class TokenService {

    private final JwtEncoder encoder;
    private final RSAKey signingKey;
    private final JwtProperties properties;
    private final Clock clock;

    public TokenService(JwtEncoder encoder, RSAKey signingKey, JwtProperties properties, Clock clock) {
        this.encoder = encoder;
        this.signingKey = signingKey;
        this.properties = properties;
        this.clock = clock;
    }

    /** RS256. Subject is the user ID; role says CUSTOMER or ADMIN. */
    public IssuedToken issue(User user) {
        var now = clock.instant();
        var expiresAt = now.plus(properties.ttl());
        var claims = JwtClaimsSet.builder()
                .issuer(ResourceServerConfig.ISSUER)
                .subject(user.id().toString())
                .issuedAt(now)
                .expiresAt(expiresAt)
                .claim("username", user.username())
                .claim(ResourceServerConfig.ROLE_CLAIM, user.role().name())
                .build();
        var header = JwsHeader.with(SignatureAlgorithm.RS256).keyId(signingKey.getKeyID()).build();
        var token = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new IssuedToken(token, expiresAt);
    }

    public record IssuedToken(String token, Instant expiresAt) {
    }
}
