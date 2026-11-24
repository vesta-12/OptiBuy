package kz.optibuy.analytics.service;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings of {@code optibuy.analytics.*} (D-40). The secret comes from the environment and has no default. Without it the
 * application starts and the two routes of the pseudonymous analytics answer {@code 503 ANALYTICS_UNAVAILABLE}; a secret that is
 * set but shorter than 32 bytes stops the start (a weak key would look like protection and be none).
 *
 * @param subjectSecret key of the HMAC of the user id, at least 32 bytes ({@code ANALYTICS_SUBJECT_SECRET})
 * @param eventRetention how long events and ratings are kept (400 days)
 * @param activityRetention how long the active time of a cafe and the daily facts of a supplier are kept (3 years)
 * @param cleanup the deletion of what is older
 */
@ConfigurationProperties("optibuy.analytics")
public record AnalyticsProperties(String subjectSecret, Duration eventRetention, Duration activityRetention, Cleanup cleanup) {

    static final int MIN_SECRET_BYTES = 32;

    public record Cleanup(boolean enabled, Duration interval) {

        public Cleanup {
            interval = interval == null ? Duration.ofHours(6) : interval;
        }
    }

    public AnalyticsProperties {
        subjectSecret = subjectSecret == null ? "" : subjectSecret;
        eventRetention = Objects.requireNonNullElse(eventRetention, Duration.ofDays(400));
        activityRetention = Objects.requireNonNullElse(activityRetention, Duration.ofDays(1095));
        cleanup = cleanup == null ? new Cleanup(true, null) : cleanup;
        if (eventRetention.isNegative() || eventRetention.isZero() || activityRetention.isNegative() || activityRetention.isZero()) {
            throw new IllegalArgumentException("optibuy.analytics retention must be positive");
        }
        if (!subjectSecret.isEmpty() && !hasSecret(subjectSecret)) {
            throw new IllegalArgumentException("optibuy.analytics.subject-secret (ANALYTICS_SUBJECT_SECRET) must be at least "
                    + MIN_SECRET_BYTES + " bytes");
        }
    }

    private static boolean hasSecret(String secret) {
        return secret.getBytes(StandardCharsets.UTF_8).length >= MIN_SECRET_BYTES;
    }

    /** Whether the pseudonyms can be made. */
    public boolean configured() {
        return !subjectSecret.isEmpty();
    }

    /** The secret must never reach a log through the generated {@code toString}. */
    @Override
    public String toString() {
        return "AnalyticsProperties[subjectSecret=***, eventRetention=" + eventRetention + ", activityRetention=" + activityRetention
                + ", cleanup=" + cleanup + "]";
    }
}
