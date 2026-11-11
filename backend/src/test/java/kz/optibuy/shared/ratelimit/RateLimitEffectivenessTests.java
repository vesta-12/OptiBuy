package kz.optibuy.shared.ratelimit;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;


import org.junit.jupiter.api.Test;

import kz.optibuy.shared.api.ApiException;

/**
 * Each check of {@link RateLimitChecks} fails against a deliberately broken implementation. The broken ones are
 * test fixtures only; nothing like them exists in the application.
 */
class RateLimitEffectivenessTests extends RateLimitTestSupport {

    /** Read the count, decide, write the count back: the textbook lost update. */
    private final class SelectThenUpdateCounter {

        private final String policy;
        private final int limit;
        private final CyclicBarrier allHaveRead;

        SelectThenUpdateCounter(String policy, int limit, int requests) {
            this.policy = policy;
            this.limit = limit;
            this.allHaveRead = new CyclicBarrier(requests);
        }

        boolean admit() {
            List<Integer> rows = jdbc.queryForList("select hits from rate_limit_counter where policy = ?", Integer.class, policy);
            int hits = rows.isEmpty() ? 0 : rows.get(0);
            try {
                // every request reads before any writes: the interleaving a busy server produces sooner or later
                allHaveRead.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException | BrokenBarrierException | TimeoutException e) {
                throw new IllegalStateException(e);
            }
            if (hits >= limit) {
                return false;
            }
            jdbc.update("""
                    insert into rate_limit_counter (policy, subject, window_start, hits, expires_at)
                    values (?, decode(repeat('00', 32), 'hex'), timestamptz '2000-01-01', ?, now() + interval '1 day')
                    on conflict (policy, subject, window_start) do update set hits = excluded.hits""", policy, hits + 1);
            return true;
        }
    }

    @Test
    void theConcurrencyCheckCatchesANonAtomicCounter() throws Exception {
        String name = policyName("lost-update");
        SelectThenUpdateCounter broken = new SelectThenUpdateCounter(name, 5, 10);
        ExecutorService executor = Executors.newFixedThreadPool(10);
        int admitted = 0;
        try {
            List<Future<Boolean>> results = new java.util.ArrayList<>();
            for (int i = 0; i < 10; i++) {
                results.add(executor.submit(broken::admit));
            }
            for (Future<Boolean> result : results) {
                admitted += result.get(60, TimeUnit.SECONDS) ? 1 : 0;
            }
        } finally {
            executor.shutdownNow();
        }
        int brokenAdmitted = admitted;
        assertThatThrownBy(() -> RateLimitChecks.admittedExactly(brokenAdmitted, 5)).isInstanceOf(AssertionError.class);
    }

    @Test
    void theBoundaryCheckCatchesALimiterThatIgnoresTheLimit() {
        assertThatThrownBy(() -> RateLimitChecks.boundary(() -> true, 3)).isInstanceOf(AssertionError.class);
        // and one that is off by one
        AtomicInteger calls = new AtomicInteger();
        assertThatThrownBy(() -> RateLimitChecks.boundary(() -> calls.incrementAndGet() <= 4, 3)).isInstanceOf(AssertionError.class);
        calls.set(0);
        assertThatThrownBy(() -> RateLimitChecks.boundary(() -> calls.incrementAndGet() <= 2, 3)).isInstanceOf(AssertionError.class);
    }

    @Test
    void theForgingCheckCatchesAResolverThatBelievesTheHeader() {
        // the usual mistake: the first address of X-Forwarded-For, from anyone
        assertThatThrownBy(() -> RateLimitChecks.forwardingHeadersCannotBeForged(request -> {
            String header = request.getHeader(ClientAddress.FORWARDED_FOR);
            return header == null ? request.getRemoteAddr() : header.split(",")[0].strip();
        })).isInstanceOf(AssertionError.class);
        // the right hop, but believed from any connection
        assertThatThrownBy(() -> RateLimitChecks.forwardingHeadersCannotBeForged(request -> {
            String[] hops = request.getHeader(ClientAddress.FORWARDED_FOR).split(",");
            return hops[hops.length - 1].strip();
        })).isInstanceOf(AssertionError.class);
        // X-Real-IP
        assertThatThrownBy(() -> RateLimitChecks.forwardingHeadersCannotBeForged(request -> request.getHeader("X-Real-IP")))
                .isInstanceOf(AssertionError.class);
        // and the real one passes
        ClientAddress real = new ClientAddress(List.of("172.30.0.10"));
        RateLimitChecks.forwardingHeadersCannotBeForged(real::of);
    }

    @Test
    void theRetryAfterCheckCatchesWrongValues() {
        long window = 900;
        long remaining = 400_500;
        // rounded down: promises a retry half a second too early
        assertThatThrownBy(() -> RateLimitChecks.retryAfter("399", window, remaining)).isInstanceOf(AssertionError.class);
        assertThatThrownBy(() -> RateLimitChecks.retryAfter("-1", window, remaining)).isInstanceOf(AssertionError.class);
        assertThatThrownBy(() -> RateLimitChecks.retryAfter("0", window, remaining)).isInstanceOf(AssertionError.class);
        assertThatThrownBy(() -> RateLimitChecks.retryAfter("400.5", window, remaining)).isInstanceOf(AssertionError.class);
        assertThatThrownBy(() -> RateLimitChecks.retryAfter("901", window, remaining)).isInstanceOf(AssertionError.class);
        assertThatThrownBy(() -> RateLimitChecks.retryAfter(null, window, remaining)).isInstanceOf(AssertionError.class);
        assertThatThrownBy(() -> RateLimitChecks.retryAfter("Wed, 21 Oct 2026 07:28:00 GMT", window, remaining))
                .isInstanceOf(AssertionError.class);
        RateLimitChecks.retryAfter("401", window, remaining);
    }

    @Test
    void theNoRunCheckCatchesAnOperationThatRunsBeforeTheLimit() {
        String name = policyName("order");
        RateLimiter limiter = limiter(Map.of(name, new RateLimitProperties.Policy(1, Duration.ofDays(1))));
        RateLimiter.Subject subject = limiter.policy(name).subject("x");
        limiter.acquire(subject);
        AtomicInteger runs = new AtomicInteger();

        // wrong order: the work is done, then the limit is asked
        assertThatThrownBy(() -> RateLimitChecks.refusedRequestDoesNotRun(runs, () -> {
            runs.incrementAndGet();
            return tryAcquire(limiter, subject);
        })).isInstanceOf(AssertionError.class);

        // right order
        RateLimitChecks.refusedRequestDoesNotRun(runs, () -> {
            try {
                limiter.acquire(subject);
            } catch (ApiException e) {
                return false;
            }
            runs.incrementAndGet();
            return true;
        });
    }
}
