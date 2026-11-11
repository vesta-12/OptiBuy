package kz.optibuy.shared.ratelimit;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings of {@code optibuy.rate-limit.*}; defaults are in {@code application.yml}. A missing or out-of-range
 * value stops the start: a limit that silently fell back to "unlimited" would look like protection and be none.
 *
 * @param secret key of the HMAC that turns a subject (address, e-mail) into the stored 32 bytes. At least 32
 *        bytes, from the environment only. Changing it starts every counter from zero
 * @param trustedProxies addresses or CIDR blocks of the proxies whose {@code X-Forwarded-For} is believed
 *        ({@link ClientAddress}). Empty: nobody's, the address of the connection is the client
 * @param lockTimeout how long a request may wait for the row of a concurrent request on the same counter
 * @param policies the limits by policy name, for example {@code auth-login-ip}
 * @param cleanup the background deletion of ended windows
 */
@ConfigurationProperties("optibuy.rate-limit")
public record RateLimitProperties(String secret, List<String> trustedProxies, Duration lockTimeout,
        Map<String, Policy> policies, Cleanup cleanup) {

    static final int MIN_SECRET_BYTES = 32;
    static final Pattern POLICY_NAME = Pattern.compile("^[a-z][a-z0-9]*(-[a-z0-9]+)*$");

    public RateLimitProperties {
        if (secret == null || secret.isBlank()) {
            throw new IllegalArgumentException("optibuy.rate-limit.secret is required (environment variable RATE_LIMIT_SECRET)");
        }
        if (secret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalArgumentException("optibuy.rate-limit.secret must have at least " + MIN_SECRET_BYTES + " bytes");
        }
        trustedProxies = trustedProxies == null
                ? List.of()
                : trustedProxies.stream().map(String::strip).filter(proxy -> !proxy.isEmpty()).toList();
        trustedProxies.forEach(AddressBlock::parse);
        Objects.requireNonNull(lockTimeout, "optibuy.rate-limit.lock-timeout");
        // lock_timeout has a resolution of a millisecond, and 0 would mean "wait forever"
        if (lockTimeout.compareTo(Duration.ofMillis(1)) < 0 || lockTimeout.compareTo(Duration.ofSeconds(10)) > 0) {
            throw new IllegalArgumentException("optibuy.rate-limit.lock-timeout must be between 1 ms and 10 s: " + lockTimeout);
        }
        policies = policies == null ? Map.of() : Map.copyOf(policies);
        policies.forEach((name, policy) -> {
            if (!POLICY_NAME.matcher(name).matches() || name.length() > 64) {
                throw new IllegalArgumentException("optibuy.rate-limit.policies: bad policy name '" + name + "'");
            }
            Objects.requireNonNull(policy, "optibuy.rate-limit.policies." + name);
        });
        Objects.requireNonNull(cleanup, "optibuy.rate-limit.cleanup");
    }

    /** The secret must never reach a log through the generated {@code toString}. */
    @Override
    public String toString() {
        return "RateLimitProperties[secret=***, trustedProxies=" + trustedProxies + ", lockTimeout=" + lockTimeout
                + ", policies=" + policies + ", cleanup=" + cleanup + "]";
    }

    /**
     * At most {@code limit} admitted requests per subject in each fixed window of length {@code window}.
     */
    public record Policy(int limit, Duration window) {

        static final Duration MIN_WINDOW = Duration.ofSeconds(1);
        static final Duration MAX_WINDOW = Duration.ofDays(1);
        static final int MAX_LIMIT = 1_000_000;

        public Policy {
            if (limit < 1 || limit > MAX_LIMIT) {
                throw new IllegalArgumentException("A rate limit must be between 1 and " + MAX_LIMIT + ": " + limit);
            }
            Objects.requireNonNull(window, "window");
            // whole milliseconds: the window is handed to PostgreSQL as a number of milliseconds
            if (window.compareTo(MIN_WINDOW) < 0 || window.compareTo(MAX_WINDOW) > 0 || window.toNanos() % 1_000_000 != 0) {
                throw new IllegalArgumentException("A rate limit window must be whole milliseconds between 1 s and 1 day: " + window);
            }
        }
    }

    /**
     * @param enabled whether the background job runs; tests switch it off and call the cleanup themselves
     * @param interval the pause between two runs
     * @param batchSize rows deleted by one short transaction
     */
    public record Cleanup(boolean enabled, Duration interval, int batchSize) {

        public Cleanup {
            Objects.requireNonNull(interval, "optibuy.rate-limit.cleanup.interval");
            if (interval.compareTo(Duration.ofSeconds(1)) < 0) {
                throw new IllegalArgumentException("optibuy.rate-limit.cleanup.interval must be at least 1 s: " + interval);
            }
            if (batchSize < 1 || batchSize > 10_000) {
                throw new IllegalArgumentException("optibuy.rate-limit.cleanup.batch-size must be between 1 and 10000: " + batchSize);
            }
        }
    }
}
