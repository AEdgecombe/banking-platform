package com.example.platform.security;

import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/**
 * Reads RSA keys from PEM text. Accepts normal multi-line PEM, PEM squashed onto one line
 * with literal "\n" (handy in .env files), or just the base64 body.
 */
public final class PemKeys {

    private PemKeys() {
    }

    /** "-----BEGIN PUBLIC KEY-----" (X.509 SubjectPublicKeyInfo). */
    public static RSAPublicKey publicKey(String pem) {
        try {
            var spec = new X509EncodedKeySpec(body(pem));
            return (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(spec);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("Not a valid RSA public key in PEM format", e);
        }
    }

    /** "-----BEGIN PRIVATE KEY-----" (PKCS#8), as written by openssl genpkey. */
    public static RSAPrivateCrtKey privateKey(String pem) {
        try {
            var spec = new PKCS8EncodedKeySpec(body(pem));
            return (RSAPrivateCrtKey) KeyFactory.getInstance("RSA").generatePrivate(spec);
        } catch (GeneralSecurityException | IllegalArgumentException | ClassCastException e) {
            throw new IllegalStateException("Not a valid RSA private key in PKCS#8 PEM format", e);
        }
    }

    public static RSAPublicKey publicKeyOf(RSAPrivateCrtKey privateKey) {
        try {
            var spec = new RSAPublicKeySpec(privateKey.getModulus(), privateKey.getPublicExponent());
            return (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(spec);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    public static String toPem(RSAPublicKey key) {
        var body = Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(key.getEncoded());
        return "-----BEGIN PUBLIC KEY-----\n" + body + "\n-----END PUBLIC KEY-----\n";
    }

    private static byte[] body(String pem) {
        if (pem == null) {
            throw new IllegalArgumentException("no key");
        }
        var base64 = pem.replace("\\n", "\n")
                .replaceAll("-----(BEGIN|END) [A-Z ]+-----", "")
                .replaceAll("\\s", "");
        return Base64.getDecoder().decode(base64);
    }
}
