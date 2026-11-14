package kz.optibuy.shared.outbound;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.support.TransactionTemplate;

import kz.optibuy.shared.idempotency.Idempotency;
import kz.optibuy.shared.idempotency.IdempotencyKey;
import kz.optibuy.shared.idempotency.IdempotentRequest;

/**
 * The message commits with the business change or not at all, and nobody sees it before the commit. The business
 * change is a row of {@code outbound_probe.note}, a schema of the tests only (the route checks of {@code B0-06}
 * fingerprint {@code public} and never see it).
 */
class OutboundTransactionTests extends OutboundTestSupport {

    @Autowired
    OutboundMessages realQueue;

    @Autowired
    Idempotency idempotency;

    @Autowired
    EntityManager entityManager;

    private Instance app;

    @BeforeEach
    void probeTable() {
        jdbc.execute("create schema if not exists outbound_probe");
        jdbc.execute("create table if not exists outbound_probe.note (id uuid primary key, text varchar(100) not null)");
        jdbc.execute("""
                create or replace function outbound_probe.fail_at_commit() returns trigger language plpgsql as $$
                begin
                    if new.text = 'fail-at-commit' then raise exception 'probe: fails at commit' using errcode = 'check_violation'; end if;
                    return null;
                end $$""");
        jdbc.execute("drop trigger if exists tr_fail_at_commit on outbound_probe.note");
        jdbc.execute("""
                create constraint trigger tr_fail_at_commit after insert on outbound_probe.note
                deferrable initially deferred for each row execute function outbound_probe.fail_at_commit()""");
        app = local();
    }

    private UUID note(String text) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into outbound_probe.note (id, text) values (?, ?)", id, text);
        return id;
    }

    private boolean noteExists(UUID id) {
        return jdbc.queryForObject("select count(*) from outbound_probe.note where id = ?", Integer.class, id) == 1;
    }

    private int messages(String category) {
        return jdbc.queryForObject("select count(*) from outbound_message where category = ?", Integer.class, category);
    }

    private static String category(String label) {
        return "test.tx-" + label + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    private static OutboundMessage mail(String category) {
        return OutboundMessage.email("tx@example.test", "S", "B", kz.optibuy.shared.i18n.ApiLanguages.RU, category, null);
    }

    @Test
    void aCommittedOperationCommitsItsMessage() {
        String category = category("commit");
        UUID[] ids = new TransactionTemplate(transactions).execute(status -> new UUID[] {note("ok"), app.queue().enqueue(mail(category))});
        assertThat(noteExists(ids[0])).isTrue();
        assertThat(row(ids[1])).containsEntry("status", "PENDING").containsEntry("attempts", 0).containsEntry("category", category);
    }

    @Test
    void aRolledBackOperationLeavesNoMessage() {
        String category = category("rollback");
        UUID[] ids = new UUID[2];
        assertThatThrownBy(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
            ids[0] = note("rolled back");
            ids[1] = app.queue().enqueue(mail(category));
            throw new IllegalStateException("the business rule fails after the message was queued");
        })).hasMessageContaining("business rule");
        assertThat(noteExists(ids[0])).isFalse();
        assertThat(messages(category)).isZero();
    }

    @Test
    void aFailureAtCommitLeavesNoMessage() {
        String category = category("commit-fails");
        assertThatThrownBy(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
            note("fail-at-commit");
            app.queue().enqueue(mail(category));
        })).isInstanceOf(DataAccessException.class);
        assertThat(messages(category)).isZero();
    }

    @Test
    void aFailedEncryptionLeavesNeitherMessageNorOperation() {
        String category = category("cipher-fails");
        OutboundProperties properties = defaults();
        OutboundCipher failing = new OutboundCipher(properties) {
            @Override
            Sealed seal(UUID id, Channel channel, byte[] plaintext) {
                throw new IllegalStateException("AES-GCM encryption failed");
            }
        };
        OutboundMessages queue = new OutboundMessages(properties, failing, app.store());
        UUID[] note = new UUID[1];
        assertThatThrownBy(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
            note[0] = note("cipher");
            queue.enqueue(mail(category));
        })).hasMessageContaining("encryption failed");
        assertThat(noteExists(note[0])).isFalse();
        assertThat(messages(category)).isZero();
    }

    @Test
    void aJpaChangeAndTheMessageShareOneConnection() {
        String category = category("jpa");
        UUID id = UUID.randomUUID();
        assertThatThrownBy(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
            entityManager.createNativeQuery("insert into outbound_probe.note (id, text) values (?, 'jpa')")
                    .setParameter(1, id).executeUpdate();
            app.queue().enqueue(mail(category));
            // both writes are in this transaction: the JDBC insert sees the JPA one
            assertThat(noteExists(id)).isTrue();
            throw new IllegalStateException("roll back both");
        })).hasMessage("roll back both");
        assertThat(noteExists(id)).isFalse();
        assertThat(messages(category)).isZero();
    }

    @Test
    void enqueueNeedsAReadWriteTransaction() {
        assertThatThrownBy(() -> realQueue.enqueue(mail(category("none"))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("inside the business transaction");
        TransactionTemplate readOnly = new TransactionTemplate(transactions);
        readOnly.setReadOnly(true);
        // the exact text of the queue's own check: PostgreSQL's refusal of a read-only INSERT also says "read-only" (audit F8)
        assertThatThrownBy(() -> readOnly.executeWithoutResult(status -> app.queue().enqueue(mail(category("ro")))))
                .isExactlyInstanceOf(IllegalStateException.class).hasMessage("enqueue cannot run in a read-only transaction");
    }

    @Test
    void aDisabledChannelRefusesAndTheOperationRollsBack() {
        // the application as configured: no mail service, no SMS provider
        assertThat(realQueue.enabled(Channel.EMAIL)).isFalse();
        assertThat(realQueue.enabled(Channel.SMS)).isFalse();
        String category = category("disabled");
        UUID[] note = new UUID[1];
        assertThatThrownBy(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
            note[0] = note("disabled");
            realQueue.enqueue(mail(category));
        })).isInstanceOfSatisfying(ChannelDisabledException.class, e -> assertThat(e.channel()).isEqualTo(Channel.EMAIL));
        assertThat(noteExists(note[0])).isFalse();
        assertThat(messages(category)).isZero();
    }

    @Test
    void aTimeToLiveLongerThanAllowedIsRefused() {
        OutboundMessage tooLong = OutboundMessage.email("tx@example.test", "S", "B", kz.optibuy.shared.i18n.ApiLanguages.RU,
                category("ttl"), Duration.ofDays(2));
        assertThatThrownBy(() -> app.enqueueCommitted(tooLong)).hasMessageContaining("max-ttl");
    }

    @Test
    void theRowRecordsTheTimeToLiveByTheDatabaseClock() {
        UUID id = app.enqueueCommitted(OutboundMessage.sms("+77011234567", "B", kz.optibuy.shared.i18n.ApiLanguages.KK,
                category("ttl-ok"), Duration.ofMinutes(10)));
        assertThat(jdbc.queryForObject("select extract(epoch from expires_at - created_at)::int from outbound_message where id = ?",
                Integer.class, id)).isEqualTo(600);
        assertThat(row(id)).containsEntry("language", "kk").containsEntry("channel", "SMS").containsEntry("max_attempts", 3);
    }

    /** A worker on another instance looks while the operation is still open: nothing; after the commit: the message. */
    @Test
    void noWorkerSeesTheMessageBeforeTheCommit() throws Exception {
        String category = category("invisible");
        Instance worker = remote(defaults(), 2);
        CountDownLatch queued = new CountDownLatch(1);
        CountDownLatch commit = new CountDownLatch(1);
        Future<UUID> operation = threads(1).submit(() -> new TransactionTemplate(transactions).execute(status -> {
            note("open");
            UUID id = app.queue().enqueue(mail(category));
            queued.countDown();
            try {
                assertThat(commit.await(30, TimeUnit.SECONDS)).isTrue();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            return id;
        }));
        assertThat(queued.await(30, TimeUnit.SECONDS)).isTrue();
        assertThat(worker.claim(10)).isEmpty();
        assertThat(worker.jdbc().queryForObject("select count(*) from outbound_message where category = ?", Integer.class, category))
                .isZero();
        assertThat(worker.sender().sends()).isZero();
        commit.countDown();
        UUID id = operation.get(30, TimeUnit.SECONDS);
        List<ClaimedMessage> claimed = worker.claim(10);
        assertThat(claimed).extracting(ClaimedMessage::id).containsExactly(id);
        assertThat(worker.processor().deliver(claimed.getFirst())).isEqualTo("SENT");
    }

    /** {@code B0-07}: the operation and its message commit with the key; a replay runs nothing, so queues nothing. */
    @Test
    void anIdempotentReplayDoesNotQueueAgain() throws Exception {
        String category = category("replay");
        IdempotentRequest request = new IdempotentRequest(UUID.randomUUID(), "outbound.probe",
                new IdempotencyKey(UUID.randomUUID()), MessageDigest.getInstance("SHA-256").digest(category.getBytes(StandardCharsets.UTF_8)));
        int[] runs = {0};
        java.util.function.Supplier<ResponseEntity<?>> operation = () -> {
            runs[0]++;
            note("idempotent");
            UUID id = app.queue().enqueue(mail(category));
            return ResponseEntity.status(HttpStatus.CREATED).body(java.util.Map.of("message", id.toString()));
        };
        ResponseEntity<byte[]> first = idempotency.execute(request, () -> { }, operation);
        ResponseEntity<byte[]> replay = idempotency.execute(request, () -> { }, operation);
        assertThat(runs[0]).isEqualTo(1);
        assertThat(replay.getStatusCode()).isEqualTo(first.getStatusCode());
        assertThat(replay.getBody()).isEqualTo(first.getBody());
        assertThat(messages(category)).isEqualTo(1);

        // a failed attempt under a new key rolls back its message together with the key
        IdempotentRequest other = new IdempotentRequest(request.userId(), "outbound.probe", new IdempotencyKey(UUID.randomUUID()),
                request.fingerprint());
        String failing = category("replay-fails");
        assertThatThrownBy(() -> idempotency.execute(other, () -> { }, () -> {
            app.queue().enqueue(mail(failing));
            throw new IllegalStateException("operation fails");
        })).hasMessage("operation fails");
        assertThat(messages(failing)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from idempotency_key where idempotency_key = ?", Integer.class,
                other.key().value())).isZero();
    }
}
