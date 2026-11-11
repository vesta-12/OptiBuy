package kz.optibuy.shared.outbound;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import kz.optibuy.shared.i18n.ApiLanguages;

/**
 * Do the queue's checks catch what they are meant to? Each check below runs twice: against the real code, where it
 * must pass, and against a deliberately wrong design written here in the test, where it must fail. The wrong designs
 * are the usual mistakes: queueing in a separate transaction, sending inside the business transaction, claiming
 * without a lock, recording a result without the lease token, retrying without a pause, storing the text in the
 * clear, deleting what failed. None of them exists outside this class.
 */
class OutboundEffectivenessTests extends OutboundTestSupport {

    interface Enqueuer {
        UUID enqueue(OutboundMessage message);
    }

    interface Claimer {
        List<UUID> claim(int limit);
    }

    interface Fence {
        boolean markSent(ClaimedMessage message);
    }

    interface Rejecter {
        void reject(ClaimedMessage message, String code);
    }

    private static OutboundMessage message(String category) {
        return OutboundMessage.email("check@example.test", "Секрет-тема", "Секрет-текст 5512", ApiLanguages.RU, category, null);
    }

    private static String category(String label) {
        return "test.check-" + label + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    private int count(String category) {
        return jdbc.queryForObject("select count(*) from outbound_message where category = ?", Integer.class, category);
    }

    // ---- the checks -------------------------------------------------------------------------------------------

    /** A rolled-back operation leaves no message. */
    void checkRollbackRemovesTheMessage(Enqueuer enqueuer) {
        String category = category("rollback");
        try {
            new TransactionTemplate(transactions).executeWithoutResult(status -> {
                enqueuer.enqueue(message(category));
                throw new IllegalStateException("business failure");
            });
        } catch (IllegalStateException expected) {
            // the operation failed
        }
        assertThat(count(category)).as("messages of a rolled-back operation").isZero();
    }

    /** While the operation is open nothing is sent, and after a rollback nothing was. */
    void checkNothingIsSentBeforeTheCommit(Enqueuer enqueuer, FakeSender sender) {
        try {
            new TransactionTemplate(transactions).executeWithoutResult(status -> {
                enqueuer.enqueue(message(category("before-commit")));
                assertThat(sender.sends()).as("sends inside the open transaction").isZero();
                throw new IllegalStateException("business failure");
            });
        } catch (IllegalStateException expected) {
            // the operation failed
        }
        assertThat(sender.sends()).as("sends of a rolled-back operation").isZero();
    }

    /** Two workers claiming at the same moment never get the same message. */
    void checkClaimsAreExclusive(Claimer first, Claimer second) throws Exception {
        local().enqueueCommitted(message(category("exclusive")));
        CountDownLatch start = new CountDownLatch(1);
        List<Future<List<UUID>>> futures = new ArrayList<>();
        for (Claimer claimer : List.of(first, second)) {
            futures.add(threads(1).submit(() -> {
                start.await();
                return claimer.claim(5);
            }));
        }
        start.countDown();
        List<UUID> claimed = new ArrayList<>();
        for (Future<List<UUID>> future : futures) {
            claimed.addAll(future.get(30, TimeUnit.SECONDS));
        }
        assertThat(claimed).as("claims of one message by two workers").hasSize(1);
    }

    /** The previous holder of a taken-over message cannot record its result. */
    void checkAStaleResultIsDropped(Fence fence) {
        Instance app = local();
        UUID id = app.enqueueCommitted(message(category("fence")));
        ClaimedMessage old = app.claim(5).getFirst();
        expireLease(id);
        ClaimedMessage current = app.claim(5).getFirst();
        fence.markSent(old);
        assertThat(row(id)).as("row after a stale result").containsEntry("status", "PROCESSING")
                .containsEntry("lease_token", current.leaseToken());
    }

    /** After a temporary failure the message waits; polling again right away gets nothing. */
    void checkRetriesWait(Function<Integer, Duration> policy) {
        Instance app = local();
        UUID id = app.enqueueCommitted(message(category("pause")));
        ClaimedMessage claimed = app.claim(5).getFirst();
        app.store().retry(claimed, "TIMEOUT", policy.apply(claimed.attempt()));
        assertThat(app.claim(5)).as("claims right after a failure").isEmpty();
        assertThat(millisUntilDue(id)).as("pause before the retry").isGreaterThanOrEqualTo(RETRY.initialDelay().toMillis() * 8 / 10 - 2_000);
    }

    /** No column of the row contains the recipient, subject or body. */
    void checkNothingIsStoredInTheClear(Enqueuer enqueuer) {
        String category = category("clear");
        UUID id = new TransactionTemplate(transactions).execute(status -> enqueuer.enqueue(message(category)));
        String row = jdbc.queryForObject("select t::text from outbound_message t where id = ?", String.class, id);
        byte[] payload = jdbc.queryForObject("select payload from outbound_message where id = ?", byte[].class, id);
        for (String secret : List.of("check@example.test", "Секрет-тема", "Секрет-текст 5512")) {
            assertThat(row).as("row text").doesNotContain(secret);
            assertThat(OutboundCipherTests.indexOf(payload, secret.getBytes(java.nio.charset.StandardCharsets.UTF_8)))
                    .as("payload bytes").isNegative();
        }
    }

    /** A message that failed for good stays visible as FAILED with its reason. */
    void checkFailuresAreKept(Rejecter rejecter) {
        Instance app = local();
        UUID id = app.enqueueCommitted(message(category("kept")));
        rejecter.reject(app.claim(5).getFirst(), "RECIPIENT_REJECTED");
        assertThat(jdbc.queryForList("select status || ':' || failure from outbound_message where id = ?", String.class, id))
                .as("record of a failed message").containsExactly("FAILED:RECIPIENT_REJECTED");
    }

    // ---- real code passes, wrong designs fail -----------------------------------------------------------------

    @Test
    void enqueueInASeparateTransaction() {
        Instance app = local();
        assertThatCode(() -> checkRollbackRemovesTheMessage(app.queue()::enqueue)).doesNotThrowAnyException();
        TransactionTemplate separate = new TransactionTemplate(transactions);
        separate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        Enqueuer broken = message -> separate.execute(status -> app.queue().enqueue(message));
        assertThatThrownBy(() -> checkRollbackRemovesTheMessage(broken)).isInstanceOf(AssertionError.class);
    }

    @Test
    void sendingInsideTheBusinessTransaction() {
        Instance app = local();
        assertThatCode(() -> checkNothingIsSentBeforeTheCommit(app.queue()::enqueue, app.sender())).doesNotThrowAnyException();
        Instance eager = local();
        Enqueuer broken = message -> {
            UUID id = eager.queue().enqueue(message);
            eager.sender().send(new EmailSender.Email(id, message.recipient(), message.subject(), message.body(), message.language()));
            return id;
        };
        assertThatThrownBy(() -> checkNothingIsSentBeforeTheCommit(broken, eager.sender())).isInstanceOf(AssertionError.class);
    }

    @Test
    void claimingWithoutALock() throws Exception {
        Instance a = remote(defaults(), 2);
        Instance b = remote(defaults(), 2);
        Claimer realA = limit -> a.claim(limit).stream().map(ClaimedMessage::id).toList();
        Claimer realB = limit -> b.claim(limit).stream().map(ClaimedMessage::id).toList();
        checkClaimsAreExclusive(realA, realB);

        finishLeftovers();
        CyclicBarrier bothHaveRead = new CyclicBarrier(2);
        Function<JdbcTemplate, Claimer> readThenUpdate = db -> limit -> {
            List<UUID> due = db.queryForList("select id from outbound_message where status = 'PENDING' and due_at <= now() "
                    + "order by due_at limit ?", UUID.class, limit);
            try {
                bothHaveRead.await(30, TimeUnit.SECONDS);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            return db.queryForList("update outbound_message set status = 'PROCESSING', lease_token = gen_random_uuid(), "
                    + "attempts = attempts + 1, due_at = now() + interval '2 minutes' where id = any(?) returning id",
                    UUID.class, (Object) due.toArray(UUID[]::new));
        };
        assertThatThrownBy(() -> checkClaimsAreExclusive(readThenUpdate.apply(a.jdbc()), readThenUpdate.apply(b.jdbc())))
                .isInstanceOf(AssertionError.class);
    }

    @Test
    void recordingWithoutTheLeaseToken() {
        Instance app = local();
        checkAStaleResultIsDropped(old -> app.store().markSent(old, null));
        Fence broken = old -> jdbc.update("update outbound_message set status = 'SENT', key_id = null, payload = null, "
                + "lease_token = null, due_at = null, finished_at = now() where id = ? and status = 'PROCESSING'", old.id()) == 1;
        assertThatThrownBy(() -> checkAStaleResultIsDropped(broken)).isInstanceOf(AssertionError.class);
    }

    @Test
    void retryingWithoutAPause() {
        RetryPolicy real = new RetryPolicy(RETRY);
        checkRetriesWait(attempt -> real.delayAfter(attempt, null));
        assertThatThrownBy(() -> checkRetriesWait(attempt -> Duration.ZERO)).isInstanceOf(AssertionError.class);
    }

    @Test
    void storingTheTextInTheClear() {
        Instance app = local();
        checkNothingIsStoredInTheClear(app.queue()::enqueue);
        OutboundProperties properties = defaults();
        OutboundCipher plain = new OutboundCipher(properties) {
            @Override
            Sealed seal(UUID id, Channel channel, byte[] plaintext) {
                // the right length and format byte, no encryption: the table's checks alone would not notice
                return new Sealed("test-a", ByteBuffer.allocate(OVERHEAD + plaintext.length).put(FORMAT).put(new byte[NONCE_BYTES])
                        .put(plaintext).array());
            }
        };
        OutboundMessages broken = new OutboundMessages(properties, plain, app.store());
        assertThatThrownBy(() -> checkNothingIsStoredInTheClear(broken::enqueue)).isInstanceOf(AssertionError.class);
    }

    @Test
    void deletingWhatFailed() {
        Instance app = local();
        checkFailuresAreKept((claimed, code) -> app.store().reject(claimed, code));
        Rejecter broken = (claimed, code) -> jdbc.update("delete from outbound_message where id = ?", claimed.id());
        assertThatThrownBy(() -> checkFailuresAreKept(broken)).isInstanceOf(AssertionError.class);
    }
}
