package kz.optibuy.shared.ratelimit;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import kz.optibuy.shared.api.ApiException;

/**
 * Fixed-window rate limits kept in PostgreSQL (rules: {@code docs/development/tasks/B0-08.md}).
 * <p>
 * A caller looks its policies up once, at start ({@link #policy}: an unconfigured name stops the start), and
 * calls {@link #acquire} before the protected work. All counters of one request are taken in one short
 * transaction of its own: each with a single {@code INSERT ... ON CONFLICT DO UPDATE}, which locks the row, so
 * concurrent requests on any number of instances are counted one after another and never both take the last
 * place. If any counter is over its limit, the transaction rolls back (a refused request uses up nothing) and the
 * caller gets {@code 429 RATE_LIMITED} with {@code Retry-After} up to the end of the longest such window.
 * <p>
 * The window and the "now" come from the database clock, so instances with drifting clocks agree. Counters are
 * keyed by an HMAC of the subject; the subject itself is never stored or logged.
 */
@Component
public class RateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RateLimiter.class);

    /** {@code lock_not_available} and {@code deadlock_detected}. */
    private static final Set<String> BUSY = Set.of("55P03", "40P01");
    /** What a client is told to wait when its counter is too busy to read: the request is refused, not let through. */
    static final Duration BUSY_RETRY = Duration.ofSeconds(1);

    private static final String COUNT = """
            insert into rate_limit_counter as c (policy, subject, window_start, hits, expires_at)
            select ?, ?, w.start, 1, w.start + ? * interval '1 millisecond'
            from (select date_bin(? * interval '1 millisecond', statement_timestamp(), timestamptz '2000-01-01 00:00:00+00') as start) w
            on conflict (policy, subject, window_start)
            do update set hits = least(c.hits + 1, ?)
            returning c.hits, ceil(extract(epoch from c.expires_at - statement_timestamp()) * 1000)::bigint""";

    private final RateLimitProperties properties;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final SecretKeySpec key;

    RateLimiter(RateLimitProperties properties, JdbcTemplate jdbc, PlatformTransactionManager transactionManager) {
        this.properties = properties;
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(transactionManager);
        this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.key = new SecretKeySpec(properties.secret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    /**
     * @throws IllegalStateException if {@code optibuy.rate-limit.policies.<name>} is not configured; call this
     *         while the application starts, so that a missing policy stops the start
     */
    public Policy policy(String name) {
        RateLimitProperties.Policy limits = properties.policies().get(name);
        if (limits == null) {
            throw new IllegalStateException("Rate limit policy '" + name + "' is not configured (optibuy.rate-limit.policies)");
        }
        return new Policy(name, limits);
    }

    /**
     * Counts this request against every given subject, or refuses it without counting.
     *
     * @throws ApiException {@code 429 RATE_LIMITED} with {@code Retry-After} if any counter is full
     * @throws IllegalStateException if called inside a transaction: the count must commit on its own, before the
     *         protected work and whatever becomes of it, and must not hold a second connection of the pool
     */
    public void acquire(Subject... subjects) {
        if (subjects.length == 0) {
            throw new IllegalArgumentException("Nothing to count");
        }
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("A rate limit is taken outside of any transaction");
        }
        // one fixed order everywhere, so two requests sharing two counters never wait for each other crosswise
        List<Counter> counters = Arrays.stream(subjects)
                .map(subject -> new Counter(subject.policy(), hmac(subject)))
                .sorted(Comparator.comparing((Counter counter) -> counter.policy().name())
                        .thenComparing(Counter::subject, Arrays::compareUnsigned))
                .distinct()
                .toList();
        Duration retryAfter;
        try {
            retryAfter = transaction.execute(status -> {
                jdbc.queryForObject("select set_config('lock_timeout', ?, true)", String.class,
                        properties.lockTimeout().toMillis() + "ms");
                Duration longest = null;
                for (Counter counter : counters) {
                    Duration wait = count(counter);
                    if (wait != null && (longest == null || wait.compareTo(longest) > 0)) {
                        longest = wait;
                    }
                }
                if (longest != null) {
                    status.setRollbackOnly();
                }
                return longest;
            });
        } catch (DataAccessException e) {
            if (!busy(e)) {
                throw e;
            }
            log.debug("A rate limit counter was too busy to read; the request is refused");
            retryAfter = BUSY_RETRY;
        }
        if (retryAfter != null) {
            throw ApiException.rateLimited(retryAfter);
        }
    }

    /** @return {@code null} if admitted, else how long until this counter's window ends */
    private Duration count(Counter counter) {
        RateLimitProperties.Policy limits = counter.policy().limits();
        long windowMillis = limits.window().toMillis();
        return jdbc.queryForObject(COUNT, (row, n) -> {
            int hits = row.getInt(1);
            if (hits <= limits.limit()) {
                return null;
            }
            return Duration.ofMillis(Math.max(0, row.getLong(2)));
        }, counter.policy().name(), counter.subject(), windowMillis, windowMillis, limits.limit() + 1);
    }

    /**
     * The policy name is part of the MAC input, so the same e-mail gives unrelated values in different policies.
     * The length prefix keeps {@code ("a-b", "c")} and {@code ("a", "b-c")} apart.
     */
    byte[] hmac(Subject subject) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            byte[] policy = subject.policy().name().getBytes(StandardCharsets.UTF_8);
            mac.update((byte) policy.length);
            mac.update(policy);
            mac.update(subject.value().getBytes(StandardCharsets.UTF_8));
            return mac.doFinal();
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("HmacSHA256 is required by every Java platform", e);
        }
    }

    private static boolean busy(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && BUSY.contains(sql.getSQLState())) {
                return true;
            }
        }
        return false;
    }

    /** A configured policy: a name and its limits. */
    public record Policy(String name, RateLimitProperties.Policy limits) {

        public Policy {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(limits, "limits");
        }

        /** This policy applied to one subject: a client address, a normalized e-mail. */
        public Subject subject(String value) {
            return new Subject(this, value);
        }
    }

    /** What is counted. The value is never stored or logged, only its HMAC. */
    public record Subject(Policy policy, String value) {

        public Subject {
            Objects.requireNonNull(policy, "policy");
            Objects.requireNonNull(value, "value");
        }

        @Override
        public String toString() {
            return "Subject[policy=" + policy.name() + ", value=***]";
        }
    }

    private record Counter(Policy policy, byte[] subject) {

        @Override
        public boolean equals(Object other) {
            return other instanceof Counter that && policy.name().equals(that.policy.name())
                    && Arrays.equals(subject, that.subject);
        }

        @Override
        public int hashCode() {
            return 31 * policy.name().hashCode() + Arrays.hashCode(subject);
        }
    }
}
