package kz.optibuy.shared.idempotency;

import java.time.Duration;
import java.util.Objects;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings of {@code optibuy.idempotency.*}; defaults are in {@code application.yml}. A value out of range stops
 * the start instead of quietly turning the protection off.
 *
 * @param retention how long a saved result is kept and replayed. The default of 24 hours is a proposal that
 *        needs the team's approval ({@code B0-07.md})
 * @param waitTimeout how long a request waits for a concurrent request with the same key before it gets
 *        {@code 409}. The waiting request holds a database connection all that time
 */
@ConfigurationProperties("optibuy.idempotency")
public record IdempotencyProperties(Duration retention, Duration waitTimeout, Cleanup cleanup) {

    static final Duration MIN_RETENTION = Duration.ofMinutes(1);
    static final Duration MAX_RETENTION = Duration.ofDays(30);
    static final Duration MIN_WAIT = Duration.ofMillis(1);
    static final Duration MAX_WAIT = Duration.ofSeconds(30);

    public IdempotencyProperties {
        Objects.requireNonNull(retention, "optibuy.idempotency.retention");
        Objects.requireNonNull(waitTimeout, "optibuy.idempotency.wait-timeout");
        Objects.requireNonNull(cleanup, "optibuy.idempotency.cleanup");
        if (retention.compareTo(MIN_RETENTION) < 0 || retention.compareTo(MAX_RETENTION) > 0) {
            throw new IllegalArgumentException("optibuy.idempotency.retention must be between 1 minute and 30 days: " + retention);
        }
        // lock_timeout has a resolution of a millisecond, and 0 would mean "wait forever"
        if (waitTimeout.compareTo(MIN_WAIT) < 0 || waitTimeout.compareTo(MAX_WAIT) > 0) {
            throw new IllegalArgumentException("optibuy.idempotency.wait-timeout must be between 1 ms and 30 s: " + waitTimeout);
        }
    }

    /**
     * @param enabled whether the background job runs; tests switch it off and call the cleanup themselves
     * @param interval the pause between two runs
     * @param batchSize rows deleted by one short transaction
     */
    public record Cleanup(boolean enabled, Duration interval, int batchSize) {

        public Cleanup {
            Objects.requireNonNull(interval, "optibuy.idempotency.cleanup.interval");
            if (interval.compareTo(Duration.ofSeconds(1)) < 0) {
                throw new IllegalArgumentException("optibuy.idempotency.cleanup.interval must be at least 1 s: " + interval);
            }
            if (batchSize < 1 || batchSize > 10_000) {
                throw new IllegalArgumentException("optibuy.idempotency.cleanup.batch-size must be between 1 and 10000: " + batchSize);
            }
        }
    }
}
