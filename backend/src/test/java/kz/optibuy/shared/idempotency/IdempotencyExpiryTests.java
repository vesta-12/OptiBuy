package kz.optibuy.shared.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContext;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.jayway.jsonpath.JsonPath;

/**
 * Expiry and the cleanup. Time is not waited for: rows are given an {@code expires_at} in the past, and the cleanup
 * is called with an explicit "now".
 */
class IdempotencyExpiryTests extends IdempotencyTestSupport {

    @Autowired
    IdempotencyCleanup cleanup;

    @Autowired
    IdempotencyProperties properties;

    @Autowired
    PlatformTransactionManager transactions;

    @Autowired
    ApplicationContext context;

    /** An hour ago, so that keys saved by other tests (24 hours ahead) are never in reach of these cleanups. */
    private static final Instant NOW = Instant.now().minus(Duration.ofHours(1)).truncatedTo(java.time.temporal.ChronoUnit.MILLIS);

    private UUID insertKey(UUID userId, Instant expiresAt) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into idempotency_key (id, user_id, operation, idempotency_key, request_fingerprint, response_status,
                    created_at, expires_at) values (?, ?, 'test.cleanup', ?, ?, 204, ?, ?)""",
                id, userId, UUID.randomUUID(), new byte[32], Timestamp.from(expiresAt.minusSeconds(60)), Timestamp.from(expiresAt));
        return id;
    }

    private boolean exists(UUID id) {
        return jdbc.queryForObject("select count(*) from idempotency_key where id = ?", Integer.class, id) == 1;
    }

    @Test
    void theRetentionIsAddedToTheTimeOfTheFirstRequest() throws Exception {
        post(owner.client(), newKey(), notesUri(), note("milk")).andExpect(status().isCreated());

        long keptMillis = jdbc.queryForObject(
                "select (extract(epoch from expires_at - created_at) * 1000)::bigint from idempotency_key where user_id = ?",
                Long.class, owner.id());
        assertThat(Duration.ofMillis(keptMillis)).isEqualTo(properties.retention()).isEqualTo(Duration.ofHours(24));
    }

    /** An expired key is forgotten even before the cleanup removes it: the request runs again, as a new one. */
    @Test
    void afterExpiryTheSameKeyIsANewRequest() throws Exception {
        String key = newKey();
        String first = body(post(owner.client(), key, notesUri(), note("milk")).andExpect(status().isCreated()));
        jdbc.update("update idempotency_key set created_at = now() - interval '2 days', expires_at = now() - interval '1 second' "
                + "where user_id = ?", owner.id());

        String again = body(post(owner.client(), key, notesUri(), note("cream")).andExpect(status().isCreated()));

        assertThat(JsonPath.<String>read(again, "$.id")).isNotEqualTo(JsonPath.<String>read(first, "$.id"));
        assertThat(noteCount()).isEqualTo(2);
        assertThat(keyRows(owner.id())).isEqualTo(1);
        // and the new result is replayed as usual
        assertThat(body(post(owner.client(), key, notesUri(), note("cream")).andExpect(status().isCreated()))).isEqualTo(again);
    }

    @Test
    void theCleanupDeletesOnlyExpiredKeysInSeveralBatches() {
        UUID user = UUID.randomUUID();
        for (int i = 0; i < 7; i++) {
            insertKey(user, NOW.minusSeconds(i));
        }
        UUID fresh = insertKey(user, NOW.plusSeconds(1));
        UUID later = insertKey(user, NOW.plusSeconds(3600));

        int deleted = cleanup.removeExpired(NOW);

        assertThat(properties.cleanup().batchSize()).isEqualTo(3);
        assertThat(deleted).isGreaterThanOrEqualTo(7);
        assertThat(keyRows(user)).isEqualTo(2);
        assertThat(exists(fresh)).isTrue();
        assertThat(exists(later)).isTrue();
        assertThat(cleanup.removeExpired(NOW)).isZero();
    }

    @Test
    void theCleanupSkipsARowAnotherTransactionHoldsAndDoesNotWaitForIt() throws Exception {
        UUID user = UUID.randomUUID();
        UUID held = insertKey(user, NOW.minusSeconds(10));
        UUID free = insertKey(user, NOW.minusSeconds(10));
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            CompletableFuture<Void> holder = CompletableFuture.runAsync(() -> new TransactionTemplate(transactions)
                    .executeWithoutResult(status -> {
                        jdbc.queryForObject("select id from idempotency_key where id = ? for update", UUID.class, held);
                        locked.countDown();
                        await(release);
                    }), executor);
            assertThat(locked.await(20, TimeUnit.SECONDS)).isTrue();

            long started = System.nanoTime();
            cleanup.removeExpired(NOW);
            assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(5));
            assertThat(exists(free)).isFalse();
            assertThat(exists(held)).isTrue();

            release.countDown();
            holder.get(20, TimeUnit.SECONDS);
            cleanup.removeExpired(NOW);
            assertThat(exists(held)).isFalse();
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    /** A key that is claimed and not committed is invisible to the cleanup, even with an expiry in the past. */
    @Test
    void theCleanupCannotTouchAnUncommittedKey() throws Exception {
        UUID user = UUID.randomUUID();
        CountDownLatch inserted = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        UUID[] id = new UUID[1];
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            CompletableFuture<Void> writer = CompletableFuture.runAsync(() -> new TransactionTemplate(transactions)
                    .executeWithoutResult(status -> {
                        id[0] = insertKey(user, NOW.minusSeconds(10));
                        inserted.countDown();
                        await(release);
                    }), executor);
            assertThat(inserted.await(20, TimeUnit.SECONDS)).isTrue();

            long started = System.nanoTime();
            cleanup.removeExpired(NOW);
            assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(5));

            release.countDown();
            writer.get(20, TimeUnit.SECONDS);
            assertThat(exists(id[0])).isTrue();
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void inTestsTheScheduleIsOffSoNoJobChangesTheDatabaseUnderAStateCheck() {
        assertThat(context.getBeanNamesForType(IdempotencyCleanupSchedule.class)).isEmpty();
        assertThat(properties.cleanup().enabled()).isFalse();
    }

    @Test
    void whenEnabledTheScheduleRunsTheCleanup() {
        IdempotencyCleanup mocked = mock(IdempotencyCleanup.class);
        new ApplicationContextRunner()
                .withBean(IdempotencyCleanup.class, () -> mocked)
                .withUserConfiguration(IdempotencyCleanupSchedule.class)
                .withPropertyValues("optibuy.idempotency.cleanup.enabled=true", "optibuy.idempotency.cleanup.interval=PT0.2S")
                .run(started -> verify(mocked, timeout(10_000).atLeastOnce()).removeExpired());
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(30, TimeUnit.SECONDS)) {
                throw new IllegalStateException("never released");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
