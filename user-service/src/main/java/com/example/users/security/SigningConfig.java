package com.example.users.security;

import com.example.platform.security.PemKeys;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import java.security.interfaces.RSAPublicKey;

/**
 * The token-issuing side. The RSA private key comes from BANKING_JWT_PRIVATE_KEY (PKCS#8 PEM,
 * e.g. from `openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048`) and never leaves
 * this service. Other services get only the public half, from /.well-known/jwks.json.
 */
@Configuration
public class SigningConfig {

    @Bean
    RSAKey signingKey(@Value("${banking.jwt.private-key:}") String privateKeyPem) throws JOSEException {
        if (privateKeyPem.isBlank()) {
            throw new IllegalStateException("Set BANKING_JWT_PRIVATE_KEY to an RSA private key in PKCS#8 PEM format");
        }
        var privateKey = PemKeys.privateKey(privateKeyPem);
        if (privateKey.getModulus().bitLength() < 2048) {
            throw new IllegalStateException("BANKING_JWT_PRIVATE_KEY must be at least 2048 bits");
        }
        var publicKey = PemKeys.publicKeyOf(privateKey);
        // kid = the key's own thumbprint, so a rotated key gets a new ID automatically
        var withoutId = new RSAKey.Builder(publicKey).build();
        return new RSAKey.Builder(publicKey).privateKey(privateKey)
                .keyID(withoutId.computeThumbprint().toString()).build();
    }

    /** Also picked up by the shared ResourceServerConfig, so this service checks tokens locally. */
    @Bean
    RSAPublicKey jwtPublicKey(RSAKey signingKey) throws JOSEException {
        return signingKey.toRSAPublicKey();
    }

    @Bean
    JwtEncoder jwtEncoder(RSAKey signingKey) {
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(signingKey)));
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
