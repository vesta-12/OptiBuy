package kz.optibuy.shared.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;

/**
 * Concurrent requests on several instances (each limiter on its own pool) sharing one PostgreSQL. Contention is
 * proven, not hoped for: a transaction of the test holds the counter row, and the requests are released only once
 * {@code pg_locks} shows every one of them waiting for it. No sleeps decide the outcome.
 */
class RateLimitConcurrencyTests extends RateLimitTestSupport {

    private static final Duration DAY = Duration.ofDays(1);
    /** The window expression of {@link RateLimiter}, so the test's own row lands in the same window. */
    private static final String WINDOW = "date_bin(interval '1 day', statement_timestamp(), timestamptz '2000-01-01 00:00:00+00')";

    /** Runs {@code requests} at once, spread over the instances, and returns how many were admitted. */
    private static int race(int requests, List<Supplier<Boolean>> instances, Runnable whileTheyRun) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(requests);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Boolean>> results = new ArrayList<>();
            for (int i = 0; i < requests; i++) {
                Supplier<Boolean> request = instances.get(i % instances.size());
                results.add(executor.submit(() -> {
                    start.await();
                    return request.get();
                }));
            }
            start.countDown();
            whileTheyRun.run();
            int admitted = 0;
            for (Future<Boolean> result : results) {
                if (result.get(60, TimeUnit.SECONDS)) {
                    admitted++;
                }
            }
            return admitted;
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void tenRequestsOnTwoInstancesForTheLastPlaceAdmitExactlyOne() throws Exception {
        String name = policyName("last");
        Map<String, RateLimitProperties.Policy> policies = Map.of(name, new RateLimitProperties.Policy(5, DAY));
        RateLimiter first = instance(5, Duration.ofSeconds(10), policies);
        RateLimiter second = instance(5, Duration.ofSeconds(10), policies);
        for (int i = 0; i < 4; i++) {
            first.acquire(first.policy(name).subject("x"));
        }
        assertThat(hits(name)).isEqualTo(4);

        int admitted;
        try (Holder holder = new Holder(); Observer observer = new Observer()) {
            holder.execute("select * from rate_limit_counter where policy = '" + name + "' for update");
            admitted = race(10, List.of(() -> tryAcquire(first, first.policy(name).subject("x")),
                    () -> tryAcquire(second, second.policy(name).subject("x"))), () -> {
                        try {
                            observer.awaitWaiters(10);
                            holder.commit();
                        } catch (Exception e) {
                            throw new IllegalStateException(e);
                        }
                    });
        }
        RateLimitChecks.admittedExactly(admitted, 1);
        assertThat(hits(name)).isEqualTo(5);
    }

    /** The first request of a window inserts the row; nine others arrive while it is not yet committed. */
    @Test
    void requestsRacingToCreateANewCounterAreCountedOneAfterAnother() throws Exception {
        String name = policyName("create");
        Map<String, RateLimitProperties.Policy> policies = Map.of(name, new RateLimitProperties.Policy(3, DAY));
        RateLimiter first = instance(5, Duration.ofSeconds(10), policies);
        RateLimiter second = instance(5, Duration.ofSeconds(10), policies);
        RateLimiter.Subject subject = first.policy(name).subject("fresh");
        String hex = java.util.HexFormat.of().formatHex(first.hmac(subject));

        int admitted;
        try (Holder holder = new Holder(); Observer observer = new Observer()) {
            holder.execute("insert into rate_limit_counter (policy, subject, window_start, hits, expires_at) select '"
                    + name + "', decode('" + hex + "', 'hex'), w, 1, w + interval '1 day' from " + WINDOW + " w");
            admitted = race(10, List.of(() -> tryAcquire(first, subject), () -> tryAcquire(second, second.policy(name).subject("fresh"))),
                    () -> {
                        try {
                            observer.awaitWaiters(10);
                            holder.commit();
                        } catch (Exception e) {
                            throw new IllegalStateException(e);
                        }
                    });
        }
        // the holder's insert took one of the three places
        RateLimitChecks.admittedExactly(admitted, 2);
        assertThat(hits(name)).isEqualTo(3);
    }

    @Test
    void thirtyRequestsOnThreeInstancesForSevenPlaces() throws Exception {
        String name = policyName("thirty");
        Map<String, RateLimitProperties.Policy> policies = Map.of(name, new RateLimitProperties.Policy(7, DAY));
        List<Supplier<Boolean>> instances = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            RateLimiter limiter = instance(10, Duration.ofSeconds(10), policies);
            instances.add(() -> tryAcquire(limiter, limiter.policy(name).subject("x")));
        }
        RateLimitChecks.admittedExactly(race(30, instances, () -> {
        }), 7);
        assertThat(hits(name)).isEqualTo(7);
    }

    /**
     * Requests taking the same two counters in opposite order would deadlock if they locked them in that order.
     * A deadlock would show as a refusal (busy counter); none happens.
     */
    @Test
    void twoCountersTakenInOppositeOrderNeverDeadlock() throws Exception {
        String a = policyName("cross-a");
        String b = policyName("cross-b");
        Map<String, RateLimitProperties.Policy> policies = Map.of(a, new RateLimitProperties.Policy(1000, DAY),
                b, new RateLimitProperties.Policy(1000, DAY));
        RateLimiter first = instance(10, Duration.ofSeconds(10), policies);
        RateLimiter second = instance(10, Duration.ofSeconds(10), policies);
        int admitted = race(40, List.of(
                () -> tryAcquire(first, first.policy(a).subject("ip"), first.policy(b).subject("mail")),
                () -> tryAcquire(second, second.policy(b).subject("mail"), second.policy(a).subject("ip"))), () -> {
                });
        assertThat(admitted).isEqualTo(40);
        assertThat(hits(a)).isEqualTo(40);
        assertThat(hits(b)).isEqualTo(40);
    }

    @Test
    void theCleanupDeletesEndedWindowsInBatchesAndKeepsRunningOnes() {
        String ended = policyName("ended");
        String running = policyName("running");
        RateLimiter limiter = limiter(Map.of(ended, new RateLimitProperties.Policy(5, DAY), running, new RateLimitProperties.Policy(5, DAY)));
        for (int i = 0; i < 7; i++) {
            limiter.acquire(limiter.policy(ended).subject("s" + i));
        }
        limiter.acquire(limiter.policy(running).subject("x"));
        jdbc.update("update rate_limit_counter set window_start = window_start - interval '2 days', "
                + "expires_at = expires_at - interval '2 days' where policy = ?", ended);

        RateLimitCleanup cleanup = new RateLimitCleanup(jdbc, properties(Duration.ofSeconds(2), Map.of()), transactions);
        assertThat(cleanup.removeExpired()).isGreaterThanOrEqualTo(7);
        assertThat(jdbc.queryForObject("select count(*) from rate_limit_counter where policy = ?", Integer.class, ended)).isZero();
        assertThat(hits(running)).isEqualTo(1);
    }

    /** The cleanup neither waits for a request that holds an ended row nor deletes it under that request. */
    @Test
    void theCleanupSkipsARowARequestHolds() throws Exception {
        String name = policyName("held");
        RateLimiter limiter = limiter(Map.of(name, new RateLimitProperties.Policy(5, DAY)));
        limiter.acquire(limiter.policy(name).subject("held"));
        limiter.acquire(limiter.policy(name).subject("free"));
        jdbc.update("update rate_limit_counter set window_start = window_start - interval '2 days', "
                + "expires_at = expires_at - interval '2 days' where policy = ?", name);
        byte[] held = limiter.hmac(limiter.policy(name).subject("held"));
        RateLimitCleanup cleanup = new RateLimitCleanup(jdbc, properties(Duration.ofSeconds(2), Map.of()), transactions);

        try (Holder holder = new Holder()) {
            holder.execute("select * from rate_limit_counter where policy = '" + name + "' and subject = decode('"
                    + java.util.HexFormat.of().formatHex(held) + "', 'hex') for update");
            long started = System.nanoTime();
            cleanup.removeExpired();
            assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(5));
            assertThat(jdbc.queryForObject("select count(*) from rate_limit_counter where policy = ?", Integer.class, name)).isEqualTo(1);
        }
        cleanup.removeExpired();
        assertThat(jdbc.queryForObject("select count(*) from rate_limit_counter where policy = ?", Integer.class, name)).isZero();
    }

    /** Cleanup and requests at the same time: the running window keeps its exact count. */
    @Test
    void theCleanupRunningAlongsideRequestsDoesNotLoseACount() throws Exception {
        String name = policyName("alongside");
        Map<String, RateLimitProperties.Policy> policies = Map.of(name, new RateLimitProperties.Policy(12, DAY));
        RateLimiter limiter = instance(8, Duration.ofSeconds(10), policies);
        RateLimitCleanup cleanup = new RateLimitCleanup(jdbc, properties(Duration.ofSeconds(2), Map.of()), transactions);
        int admitted = race(20, List.of(() -> tryAcquire(limiter, limiter.policy(name).subject("x")), () -> {
            cleanup.removeExpired();
            return tryAcquire(limiter, limiter.policy(name).subject("x"));
        }), () -> {
        });
        RateLimitChecks.admittedExactly(admitted, 12);
        assertThat(hits(name)).isEqualTo(12);
    }
}
