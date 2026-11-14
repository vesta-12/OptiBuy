package kz.optibuy.shared.outbound;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.DoubleSupplier;

/**
 * Pause before the next attempt (see {@link OutboundProperties.Retry}). Plain arithmetic in milliseconds, safe from
 * overflow: the exponent stops growing once the cap is reached, and a provider's Retry-After is cut at one day.
 */
final class RetryPolicy {

    static final Duration MIN_DELAY = Duration.ofSeconds(1);
    static final Duration MAX_RETRY_AFTER = Duration.ofDays(1);

    private final OutboundProperties.Retry settings;
    private final DoubleSupplier random;

    RetryPolicy(OutboundProperties.Retry settings) {
        this(settings, () -> ThreadLocalRandom.current().nextDouble());
    }

    /** @param random values in {@code [0, 1)}; the tests pass fixed ones */
    RetryPolicy(OutboundProperties.Retry settings, DoubleSupplier random) {
        this.settings = settings;
        this.random = random;
    }

    /**
     * @param failedAttempts attempts made so far, at least 1
     * @param retryAfter what the provider asked for, or {@code null}
     */
    Duration delayAfter(int failedAttempts, Duration retryAfter) {
        if (failedAttempts < 1) {
            throw new IllegalArgumentException("failedAttempts must be at least 1");
        }
        long initial = settings.initialDelay().toMillis();
        long max = settings.maxDelay().toMillis();
        long base = initial;
        for (int i = 1; i < failedAttempts && base < max; i++) {
            base = base > max / 2 ? max : base * 2;
        }
        base = Math.min(base, max);
        double shift = settings.jitter() * (2 * random.getAsDouble() - 1);
        long delay = Math.round(base * (1 + shift));
        if (retryAfter != null) {
            delay = Math.max(delay, (retryAfter.compareTo(MAX_RETRY_AFTER) > 0 ? MAX_RETRY_AFTER : retryAfter).toMillis());
        }
        return Duration.ofMillis(Math.max(delay, MIN_DELAY.toMillis()));
    }
}
