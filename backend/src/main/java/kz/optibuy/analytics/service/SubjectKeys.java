package kz.optibuy.analytics.service;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * {@code key = HMAC-SHA256(ANALYTICS_SUBJECT_SECRET, userId)}: the only link between a user and a pseudonym. Whoever holds the
 * secret and knows a user id can find the pseudonym of the user (pseudonymization, not anonymity); a database without the secret
 * says nothing about whose events these are. The same user always has the same key, on every device.
 */
final class SubjectKeys {

    private final SecretKeySpec secret;

    SubjectKeys(String secret) {
        this.secret = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    byte[] keyOf(UUID userId) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(secret);
            return mac.doFinal(userId.toString().getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("HmacSHA256 is required by every Java platform", e);
        }
    }
}
