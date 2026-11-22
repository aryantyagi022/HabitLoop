package com.habitloop.integration.service;

import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * Partners sign the exact request body with the per-connection secret:
 * {@code X-Partner-Signature: sha256=<hex(HMAC_SHA256(secret, body))>}.
 * Comparison is constant-time to avoid timing attacks.
 */
@Component
public class WebhookSignatureVerifier {
    public static final String PREFIX = "sha256=";

    public String sign(String secret, byte[] body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return PREFIX + HexFormat.of().formatHex(mac.doFinal(body));
        } catch (Exception e) {
            throw new IllegalStateException("HMAC failure", e);
        }
    }

    public boolean verify(String secret, byte[] body, String header) {
        if (header == null || !header.startsWith(PREFIX)) return false;
        byte[] expected = sign(secret, body).getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expected, header.trim().getBytes(StandardCharsets.UTF_8));
    }
}
