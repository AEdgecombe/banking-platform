package com.example.platform.security;

import org.junit.jupiter.api.Test;

import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateCrtKey;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PemKeysTest {

    @Test
    void readsPrivateKeyInEveryAcceptedShapeAndDerivesPublicKey() throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        var pair = generator.generateKeyPair();
        var body = Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(pair.getPrivate().getEncoded());
        var pem = "-----BEGIN PRIVATE KEY-----\n" + body + "\n-----END PRIVATE KEY-----\n";

        for (var shape : new String[]{pem, pem.replace("\n", "\\n"), body}) {
            RSAPrivateCrtKey key = PemKeys.privateKey(shape);
            assertThat(PemKeys.publicKeyOf(key)).isEqualTo(pair.getPublic());
        }
    }

    @Test
    void publicKeyRoundTripsThroughPem() throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        var publicKey = generator.generateKeyPair().getPublic();

        assertThat(PemKeys.publicKey(PemKeys.toPem((java.security.interfaces.RSAPublicKey) publicKey)))
                .isEqualTo(publicKey);
    }

    @Test
    void garbageIsAClearError() {
        assertThatThrownBy(() -> PemKeys.privateKey("not a key"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("PKCS#8");
    }
}
