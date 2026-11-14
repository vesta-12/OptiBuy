package kz.optibuy.shared.outbound;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

/**
 * A message this worker holds until {@code leaseUntil}. Only {@code leaseToken} lets it record a result: if the lease
 * ran out and another worker took the message, the token no longer matches and the late result is dropped.
 *
 * @param attempt the number of this attempt, from 1
 * @param requestId the id of the request that queued it ({@code B0-10}), {@code null} if none
 */
record ClaimedMessage(UUID id, Channel channel, String category, Locale language, String keyId, byte[] ciphertext,
        UUID leaseToken, int attempt, int maxAttempts, Instant leaseUntil, Instant expiresAt, String requestId) {

    @Override
    public String toString() {
        return "ClaimedMessage[id=" + id + ", channel=" + channel + ", category=" + category + ", attempt=" + attempt
                + "/" + maxAttempts + ", keyId=" + keyId + "]";
    }
}
