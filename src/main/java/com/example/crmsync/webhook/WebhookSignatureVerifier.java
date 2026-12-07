package com.example.crmsync.webhook;

import com.example.crmsync.config.SyncProperties;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.util.HexFormat;

/**
 * Verifies {@code X-Signature: sha256=<hex>} where hex = HMAC_SHA256(secret, timestamp + "." + rawBody).
 * Same scheme used by Stripe, Shopify, GitHub and most CRMs (header names differ).
 */
@Component
public class WebhookSignatureVerifier {

    private final byte[] secret;
    private final Duration tolerance;
    private final Clock clock;

    public WebhookSignatureVerifier(SyncProperties props, Clock clock) {
        this.secret = props.webhook().secret().getBytes(StandardCharsets.UTF_8);
        this.tolerance = props.webhook().tolerance();
        this.clock = clock;
    }

    public void verify(String rawBody, String timestampHeader, String signatureHeader) {
        long ts;
        try {
            ts = Long.parseLong(timestampHeader);
        } catch (NumberFormatException e) {
            throw new InvalidSignatureException("Invalid timestamp");
        }
        long age = Math.abs(clock.instant().getEpochSecond() - ts);
        if (age > tolerance.toSeconds()) {
            throw new InvalidSignatureException("Timestamp outside tolerance (possible replay)");
        }
        if (signatureHeader == null || !signatureHeader.startsWith("sha256=")) {
            throw new InvalidSignatureException("Missing sha256 signature");
        }
        byte[] expected = sign(ts + "." + rawBody);
        byte[] given;
        try {
            given = HexFormat.of().parseHex(signatureHeader.substring("sha256=".length()));
        } catch (IllegalArgumentException e) {
            throw new InvalidSignatureException("Malformed signature");
        }
        // Constant-time comparison to avoid timing attacks.
        if (!MessageDigest.isEqual(expected, given)) {
            throw new InvalidSignatureException("Signature mismatch");
        }
    }

    public String signatureFor(long timestamp, String rawBody) {
        return "sha256=" + HexFormat.of().formatHex(sign(timestamp + "." + rawBody));
    }

    private byte[] sign(String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
