package kz.optibuy.shared.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.zaxxer.hikari.HikariDataSource;

/** The counter on the real PostgreSQL 18: boundaries, windows, refusals, storage, failures. One request at a time. */
class RateLimiterTests extends RateLimitTestSupport {

    private static final Duration DAY = Duration.ofDays(1);

    @Test
    void admitsUpToTheLimitAndRefusesTheNextWithoutCountingIt() {
        String name = policyName("boundary");
        RateLimiter limiter = limiter(Map.of(name, new RateLimitProperties.Policy(3, DAY)));
        RateLimiter.Subject subject = limiter.policy(name).subject("203.0.113.7");

        assertThat(tryAcquire(limiter, subject)).isTrue();
        assertThat(hits(name)).isEqualTo(1);
        assertThat(tryAcquire(limiter, subject)).isTrue();
        assertThat(tryAcquire(limiter, subject)).isTrue();
        assertThat(hits(name)).isEqualTo(3);
        assertThat(tryAcquire(limiter, subject)).isFalse();
        assertThat(tryAcquire(limiter, subject)).isFalse();
        assertThat(hits(name)).isEqualTo(3);
    }

    @Test
    void aLimitOfOneAdmitsExactlyOne() {
        String name = policyName("one");
        RateLimiter limiter = limiter(Map.of(name, new RateLimitProperties.Policy(1, DAY)));
        RateLimiter.Subject subject = limiter.policy(name).subject("x");
        assertThat(tryAcquire(limiter, subject)).isTrue();
        assertThat(tryAcquire(limiter, subject)).isFalse();
    }

    @Test
    void retryAfterIsTheRestOfTheWindowRoundedUp() throws InterruptedException {
        awaitRoomInWindow(jdbc, Duration.ofMinutes(15), Duration.ofSeconds(30));
        String name = policyName("retry");
        RateLimiter limiter = limiter(Map.of(name, new RateLimitProperties.Policy(1, Duration.ofMinutes(15))));
        RateLimiter.Subject subject = limiter.policy(name).subject("x");
        limiter.acquire(subject);

        long before = remainingMillis(name);
        long retryAfter = retryAfterSeconds(limiter, subject);
        long after = remainingMillis(name);

        // never earlier than the window allows, never longer than the window
        assertThat(retryAfter).isBetween(Math.max(1, Math.floorDiv(after, 1000)), Math.ceilDiv(before, 1000) + 1)
                .isLessThanOrEqualTo(15 * 60);
        assertThat(retryAfter * 1000).isGreaterThanOrEqualTo(after);
        RateLimitChecks.retryAfter(Long.toString(retryAfter), 15 * 60, after);
    }

    @Test
    void windowsAreAlignedByTheDatabaseClock() {
        String name = policyName("align");
        RateLimiter limiter = limiter(Map.of(name, new RateLimitProperties.Policy(5, Duration.ofMinutes(15))));
        limiter.acquire(limiter.policy(name).subject("x"));

        Map<String, Object> row = jdbc.queryForMap("""
                select (extract(epoch from window_start) * 1000)::bigint as start_ms,
                       (extract(epoch from expires_at - window_start) * 1000)::bigint as length_ms,
                       window_start <= clock_timestamp() and clock_timestamp() < expires_at + interval '1 minute' as current
                from rate_limit_counter where policy = ?""", name);
        assertThat((Long) row.get("start_ms") % Duration.ofMinutes(15).toMillis()).isZero();
        assertThat(row.get("length_ms")).isEqualTo(Duration.ofMinutes(15).toMillis());
        assertThat(row.get("current")).isEqualTo(true);
    }

    @Test
    void aNewWindowStartsFromZero() {
        String name = policyName("rollover");
        RateLimiter limiter = limiter(Map.of(name, new RateLimitProperties.Policy(2, DAY)));
        RateLimiter.Subject subject = limiter.policy(name).subject("x");
        limiter.acquire(subject);
        limiter.acquire(subject);
        assertThat(tryAcquire(limiter, subject)).isFalse();

        // the full window becomes the previous one, exactly as the clock would make it
        jdbc.update("update rate_limit_counter set window_start = window_start - interval '1 day', "
                + "expires_at = expires_at - interval '1 day' where policy = ?", name);

        assertThat(tryAcquire(limiter, subject)).isTrue();
        assertThat(jdbc.queryForList("select hits from rate_limit_counter where policy = ? order by window_start",
                Integer.class, name)).containsExactly(2, 1);
    }

    @Test
    void subjectsAndPoliciesAreCountedApart() {
        String a = policyName("a");
        String b = policyName("b");
        RateLimiter limiter = limiter(Map.of(a, new RateLimitProperties.Policy(1, DAY), b, new RateLimitProperties.Policy(1, DAY)));

        assertThat(tryAcquire(limiter, limiter.policy(a).subject("one"))).isTrue();
        assertThat(tryAcquire(limiter, limiter.policy(a).subject("two"))).isTrue();
        assertThat(tryAcquire(limiter, limiter.policy(b).subject("one"))).isTrue();
        assertThat(tryAcquire(limiter, limiter.policy(a).subject("one"))).isFalse();
        assertThat(tryAcquire(limiter, limiter.policy(b).subject("two"))).isTrue();
    }

    @Test
    void aRefusalByOneCounterLeavesTheOthersUntouched() {
        String address = policyName("ip");
        String email = policyName("email");
        RateLimiter limiter = limiter(Map.of(address, new RateLimitProperties.Policy(10, DAY), email, new RateLimitProperties.Policy(1, DAY)));
        RateLimiter.Subject ip = limiter.policy(address).subject("203.0.113.7");
        RateLimiter.Subject mail = limiter.policy(email).subject("victim@example.com");

        assertThat(tryAcquire(limiter, ip, mail)).isTrue();
        assertThat(tryAcquire(limiter, ip, mail)).isFalse();
        assertThat(tryAcquire(limiter, mail, ip)).isFalse();

        assertThat(hits(address)).isEqualTo(1);
        assertThat(hits(email)).isEqualTo(1);
    }

    @Test
    void retryAfterOfSeveralFullCountersIsTheLongestWait() {
        String shortWindow = policyName("short");
        String longWindow = policyName("long");
        RateLimiter limiter = limiter(Map.of(shortWindow, new RateLimitProperties.Policy(1, Duration.ofSeconds(1)),
                longWindow, new RateLimitProperties.Policy(1, DAY)));
        RateLimiter.Subject s = limiter.policy(shortWindow).subject("x");
        RateLimiter.Subject l = limiter.policy(longWindow).subject("x");
        limiter.acquire(s, l);
        long before = remainingMillis(longWindow);
        long retryAfter = retryAfterSeconds(limiter, s, l);
        assertThat(retryAfter).isGreaterThan(1).isLessThanOrEqualTo(Math.ceilDiv(before, 1000) + 1);
    }

    @Test
    void theSameSubjectTwiceInOneRequestCountsOnce() {
        String name = policyName("dup");
        RateLimiter limiter = limiter(Map.of(name, new RateLimitProperties.Policy(5, DAY)));
        RateLimiter.Subject subject = limiter.policy(name).subject("x");
        limiter.acquire(subject, limiter.policy(name).subject("x"));
        assertThat(hits(name)).isEqualTo(1);
    }

    @Test
    void onlyAnHmacOfTheSubjectIsStored() throws Exception {
        String name = policyName("hmac");
        String email = "Somebody.Private+tag@example.com";
        RateLimiter limiter = limiter(Map.of(name, new RateLimitProperties.Policy(5, DAY)));
        limiter.acquire(limiter.policy(name).subject(email));

        byte[] stored = jdbc.queryForObject("select subject from rate_limit_counter where policy = ?", byte[].class, name);
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        mac.update((byte) name.length());
        mac.update(name.getBytes(StandardCharsets.UTF_8));
        assertThat(stored).hasSize(32).isEqualTo(mac.doFinal(email.getBytes(StandardCharsets.UTF_8)));
        assertThat(new String(stored, StandardCharsets.ISO_8859_1)).doesNotContain("example");
        assertThat(jdbc.queryForObject("select count(*) from rate_limit_counter where policy = ? and "
                + "position(convert_to('example.com', 'UTF8') in subject) > 0", Integer.class, name)).isZero();

        // another secret gives another value, and the policy is part of the input
        RateLimiter other = new RateLimiter(new RateLimitProperties("another-secret-of-at-least-32-bytes!!", List.of(),
                Duration.ofSeconds(2), Map.of(name, new RateLimitProperties.Policy(5, DAY)), NO_CLEANUP), jdbc, transactions);
        assertThat(other.hmac(other.policy(name).subject(email))).isNotEqualTo(stored);
        assertThat(limiter.policy(name).subject(email).toString()).doesNotContain(email);
    }

    @Test
    void anUnconfiguredPolicyIsAStartupError() {
        RateLimiter limiter = limiter(Map.of());
        assertThatThrownBy(() -> limiter.policy("auth-nothing")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("auth-nothing");
    }

    @Test
    void nothingToCountIsAProgrammingError() {
        RateLimiter limiter = limiter(Map.of());
        assertThatThrownBy(limiter::acquire).isInstanceOf(IllegalArgumentException.class);
    }

    /** Inside a transaction the count would be rolled back with a failed operation, and it would hold a second connection. */
    @Test
    void refusesToRunInsideATransaction() {
        String name = policyName("tx");
        RateLimiter limiter = limiter(Map.of(name, new RateLimitProperties.Policy(5, DAY)));
        assertThatThrownBy(() -> new TransactionTemplate(transactions).executeWithoutResult(
                status -> limiter.acquire(limiter.policy(name).subject("x"))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("outside of any transaction");
        assertThat(hits(name)).isNull();
    }

    /** The count commits on its own: what the protected operation does afterwards cannot undo it. */
    @Test
    void theCountSurvivesAFailingOperation() {
        String name = policyName("commit");
        RateLimiter limiter = limiter(Map.of(name, new RateLimitProperties.Policy(5, DAY)));
        assertThatThrownBy(() -> {
            limiter.acquire(limiter.policy(name).subject("x"));
            new TransactionTemplate(transactions).executeWithoutResult(status -> {
                jdbc.queryForObject("select 1", Integer.class);
                throw new IllegalStateException("the operation failed");
            });
        }).hasMessage("the operation failed");
        assertThat(hits(name)).isEqualTo(1);
    }

    /** A counter row held too long by another transaction refuses the request: it is never let through unchecked. */
    @Test
    void aCounterThatStaysLockedRefusesInsteadOfAdmitting() throws Exception {
        String name = policyName("busy");
        RateLimiter limiter = instance(2, Duration.ofMillis(300), Map.of(name, new RateLimitProperties.Policy(100, DAY)));
        RateLimiter.Subject subject = limiter.policy(name).subject("x");
        limiter.acquire(subject);
        try (Holder holder = new Holder()) {
            holder.execute("select * from rate_limit_counter where policy = '" + name + "' for update");
            long started = System.nanoTime();
            assertThat(retryAfterSeconds(limiter, subject)).isEqualTo(RateLimiter.BUSY_RETRY.toSeconds());
            assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(5));
        }
        assertThat(hits(name)).isEqualTo(1);
        assertThat(tryAcquire(limiter, subject)).isTrue();
    }

    /** No database, no admission: the error goes up (500), the protected work never starts. */
    @Test
    void aDatabaseFailureIsNotAnAdmission() {
        String name = policyName("down");
        HikariDataSource closed = pool(1);
        closed.close();
        RateLimiter limiter = new RateLimiter(properties(Duration.ofSeconds(2), Map.of(name, new RateLimitProperties.Policy(5, DAY))),
                new JdbcTemplate(closed), new DataSourceTransactionManager(closed));
        boolean[] ran = {false};
        assertThatThrownBy(() -> {
            limiter.acquire(limiter.policy(name).subject("x"));
            ran[0] = true;
        }).isNotInstanceOf(kz.optibuy.shared.api.ApiException.class)
                .satisfiesAnyOf(e -> assertThat(e).isInstanceOf(DataAccessException.class),
                        e -> assertThat(e).hasRootCauseInstanceOf(java.sql.SQLException.class),
                        e -> assertThat(e).isInstanceOf(org.springframework.transaction.TransactionException.class));
        assertThat(ran[0]).isFalse();
    }

    /** Counters live in the database: a restarted or second instance continues the same count. */
    @Test
    void anotherInstanceSeesTheSameCount() throws Exception {
        String name = policyName("restart");
        Map<String, RateLimitProperties.Policy> policies = Map.of(name, new RateLimitProperties.Policy(3, DAY));
        RateLimiter first = instance(1, Duration.ofSeconds(2), policies);
        RateLimiter second = instance(1, Duration.ofSeconds(2), policies);
        assertThat(tryAcquire(first, first.policy(name).subject("x"))).isTrue();
        assertThat(tryAcquire(second, second.policy(name).subject("x"))).isTrue();
        assertThat(CompletableFuture.supplyAsync(() -> tryAcquire(first, first.policy(name).subject("x"))).get(20, TimeUnit.SECONDS)).isTrue();
        assertThat(tryAcquire(second, second.policy(name).subject("x"))).isFalse();
        assertThat(tryAcquire(first, first.policy(name).subject("x"))).isFalse();
    }
}
