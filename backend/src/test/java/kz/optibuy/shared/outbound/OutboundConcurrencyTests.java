package kz.optibuy.shared.outbound;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

/**
 * Several instances on one database: exclusive claims, leases, takeovers, fencing, crashes at every step, cleanup
 * running alongside. Each "instance" has its own connection pool and shares nothing else with the others.
 */
class OutboundConcurrencyTests extends OutboundTestSupport {

    /** Starts all tasks at once and returns their results. */
    private <T> List<T> together(int count, Callable<T> task) throws Exception {
        ExecutorService executor = threads(count);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<T>> futures = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            futures.add(executor.submit(() -> {
                start.await();
                return task.call();
            }));
        }
        start.countDown();
        List<T> results = new ArrayList<>();
        for (Future<T> future : futures) {
            results.add(future.get(60, TimeUnit.SECONDS));
        }
        return results;
    }

    private List<Instance> instances(int count) {
        List<Instance> instances = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            instances.add(remote(defaults(), 4));
        }
        return instances;
    }

    @Test
    void manyWorkersOneMessageOneClaim() throws Exception {
        List<Instance> workers = instances(3);
        for (int round = 0; round < 20; round++) {
            UUID id = local().enqueueCommitted(email("one-of-many"));
            int[] next = {0};
            List<List<ClaimedMessage>> claims = together(12, () -> {
                Instance worker;
                synchronized (next) {
                    worker = workers.get(next[0]++ % workers.size());
                }
                return worker.claim(5);
            });
            assertThat(claims.stream().mapToInt(List::size).sum()).as("round %d", round).isEqualTo(1);
            assertThat(row(id)).containsEntry("attempts", 1).containsEntry("status", "PROCESSING");
        }
    }

    /** A row locked by a claim in progress is skipped, not waited for, and taken once the lock is gone. */
    @Test
    void aLockedMessageIsSkippedNotWaitedFor() throws Exception {
        UUID id = local().enqueueCommitted(email("locked"));
        Instance worker = remote(defaults(), 2);
        try (Connection holder = rawConnection()) {
            holder.setAutoCommit(false);
            try (PreparedStatement lock = holder.prepareStatement("select id from outbound_message where id = ? for update")) {
                lock.setObject(1, id);
                lock.executeQuery().close();
            }
            long started = System.nanoTime();
            assertThat(together(5, () -> worker.claim(5))).allSatisfy(claimed -> assertThat(claimed).isEmpty());
            assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(10));
            holder.rollback();
        }
        assertThat(worker.claim(5)).extracting(ClaimedMessage::id).containsExactly(id);
    }

    @Test
    void workersShareTheQueueWithoutOverlap() throws Exception {
        Instance producer = local();
        Set<UUID> queued = new HashSet<>();
        for (int i = 0; i < 30; i++) {
            queued.add(producer.enqueueCommitted(i % 2 == 0 ? email("share-" + i) : sms("share-" + i)));
        }
        List<Instance> workers = instances(3);
        List<List<UUID>> handled = together(3, () -> {
            Instance worker;
            synchronized (workers) {
                worker = workers.removeFirst();
            }
            List<UUID> mine = new ArrayList<>();
            List<ClaimedMessage> batch;
            while (!(batch = worker.claim(4)).isEmpty()) {
                for (ClaimedMessage message : batch) {
                    assertThat(worker.processor().deliver(message)).isEqualTo("SENT");
                    mine.add(message.id());
                }
            }
            return mine;
        });
        List<UUID> all = handled.stream().flatMap(List::stream).toList();
        assertThat(all).doesNotHaveDuplicates().containsExactlyInAnyOrderElementsOf(queued);
        assertThat(jdbc.queryForObject("select count(*) from outbound_message where id = any(?) and status = 'SENT' and attempts = 1",
                Integer.class, (Object) queued.toArray(UUID[]::new))).isEqualTo(30);
    }

    /** Crash 1: the worker dies before its claim commits. The message is as if nobody had looked. */
    @Test
    void aCrashBeforeTheClaimCommitsChangesNothing() throws Exception {
        UUID id = local().enqueueCommitted(email("crash-before-commit"));
        try (Connection dying = rawConnection()) {
            dying.setAutoCommit(false);
            try (PreparedStatement claim = dying.prepareStatement("""
                    update outbound_message set status = 'PROCESSING', lease_token = gen_random_uuid(), attempts = attempts + 1,
                        due_at = now() + interval '2 minutes' where id = ?""")) {
                claim.setObject(1, id);
                assertThat(claim.executeUpdate()).isEqualTo(1);
            }
            // the connection is closed without a commit: the process died
        }
        assertThat(row(id)).containsEntry("status", "PENDING").containsEntry("attempts", 0).containsEntry("lease_token", null);
        assertThat(local().claim(5)).extracting(ClaimedMessage::id).containsExactly(id);
    }

    /** Crash 2 and recovery: the worker claimed and died; after the lease another instance takes the message over. */
    @Test
    void anAbandonedClaimIsTakenOverAfterTheLease() {
        Instance first = remote(defaults(), 2);
        Instance second = remote(defaults(), 2);
        UUID id = local().enqueueCommitted(email("abandoned"));
        ClaimedMessage dead = first.claim(5).getFirst();
        assertThat(second.claim(5)).as("the lease still holds").isEmpty();
        expireLease(id);
        ClaimedMessage takeover = second.claim(5).getFirst();
        assertThat(takeover.id()).isEqualTo(id);
        assertThat(takeover.attempt()).isEqualTo(2);
        assertThat(takeover.leaseToken()).isNotEqualTo(dead.leaseToken());
        assertThat(second.processor().deliver(takeover)).isEqualTo("SENT");
    }

    /** A late result of the previous holder changes nothing: neither before nor after the new holder's result. */
    @Test
    void aStaleWorkerCannotOverwriteTheNewClaim() {
        Instance first = remote(defaults(), 2);
        Instance second = remote(defaults(), 2);
        UUID id = local().enqueueCommitted(email("stale"));
        ClaimedMessage old = first.claim(5).getFirst();
        expireLease(id);
        ClaimedMessage current = second.claim(5).getFirst();

        assertThat(first.store().markSent(old, "late")).isFalse();
        assertThat(first.store().reject(old, "RECIPIENT_REJECTED")).isFalse();
        assertThat(first.store().retry(old, "TIMEOUT", Duration.ofSeconds(30))).isNull();
        assertThat(row(id)).containsEntry("status", "PROCESSING").containsEntry("lease_token", current.leaseToken())
                .containsEntry("failure", null);

        first.sender().answer(new SendResult.Reject("RECIPIENT_REJECTED"));
        assertThat(first.processor().deliver(old)).isEqualTo(OutboundProcessor.STALE);
        assertThat(second.processor().deliver(current)).isEqualTo("SENT");
        assertThat(first.store().reject(old, "RECIPIENT_REJECTED")).isFalse();
        assertThat(row(id)).containsEntry("status", "SENT");
    }

    /**
     * Crash 3 and the slow provider: the send outlives its lease, another instance sends the same message, and the
     * slow result arrives last. The database keeps one result; the provider got the message twice, with the same id
     * both times: this is the documented at-least-once case. While the send is in flight, nothing of it holds a
     * transaction or a lock.
     */
    @Test
    void aSendThatOutlivesItsLease() throws Exception {
        Instance slow = remote(defaults(), 2);
        Instance other = remote(defaults(), 2);
        UUID id = local().enqueueCommitted(email("slow"));
        ClaimedMessage claimed = slow.claim(5).getFirst();
        slow.sender().hold();
        Future<String> inFlight = threads(1).submit(() -> slow.processor().deliver(claimed));
        await(() -> slow.sender().arrived() == 1, Duration.ofSeconds(30), "the send to start");

        try (Connection observer = rawConnection(); Statement statement = observer.createStatement()) {
            try (ResultSet locks = statement.executeQuery("""
                    select count(*) from pg_locks l join pg_class c on c.oid = l.relation
                    where c.relname = 'outbound_message' and l.pid <> pg_backend_pid()""")) {
                locks.next();
                assertThat(locks.getInt(1)).as("no lock on the queue during the send").isZero();
            }
            try (ResultSet open = statement.executeQuery("""
                    select count(*) from pg_stat_activity
                    where datname = current_database() and state like 'idle in transaction%' and pid <> pg_backend_pid()""")) {
                open.next();
                assertThat(open.getInt(1)).as("no transaction open during the send").isZero();
            }
        }

        expireLease(id);
        ClaimedMessage takeover = other.claim(5).getFirst();
        assertThat(other.processor().deliver(takeover)).isEqualTo("SENT");
        slow.sender().release();
        assertThat(inFlight.get(30, TimeUnit.SECONDS)).isEqualTo(OutboundProcessor.STALE);
        assertThat(row(id)).containsEntry("status", "SENT").containsEntry("attempts", 2);
        assertThat(slow.sender().emails).extracting(EmailSender.Email::messageId).containsExactly(id);
        assertThat(other.sender().emails).extracting(EmailSender.Email::messageId).containsExactly(id);
    }

    /** Crash 4: the provider took the message, the worker died before recording it. Sent again, same id. */
    @Test
    void aCrashAfterTheProviderAcceptedLeadsToOneMoreSend() {
        OutboundProperties properties = defaults();
        Instance dying = instance(properties, jdbc, transactions, store -> new OutboundStore(jdbc, transactions) {
            @Override
            boolean markSent(ClaimedMessage message, String providerReference) {
                throw new IllegalStateException("the process died before the result was written");
            }
        });
        UUID id = dying.enqueueCommitted(sms("accepted-then-crash"));
        ClaimedMessage claimed = dying.claim(5).getFirst();
        try {
            dying.processor().deliver(claimed);
        } catch (IllegalStateException expected) {
            // the worker logs this and moves on; the row stays claimed until the lease runs out
        }
        assertThat(row(id)).containsEntry("status", "PROCESSING");
        expireLease(id);
        Instance recovering = remote(properties, 2);
        assertThat(recovering.processor().deliver(recovering.claim(5).getFirst())).isEqualTo("SENT");
        assertThat(dying.sender().texts).extracting(SmsSender.Sms::messageId).containsExactly(id);
        assertThat(recovering.sender().texts).extracting(SmsSender.Sms::messageId).containsExactly(id);
    }

    /** Crash 7: many workers race to recover the same abandoned message; one wins. */
    @Test
    void manyWorkersRaceForOneAbandonedMessage() throws Exception {
        List<Instance> workers = instances(3);
        for (int round = 0; round < 10; round++) {
            UUID id = local().enqueueCommitted(email("race-" + round));
            UUID firstToken = workers.getFirst().claim(5).getFirst().leaseToken();
            expireLease(id);
            int[] next = {0};
            List<List<ClaimedMessage>> claims = together(12, () -> {
                Instance worker;
                synchronized (next) {
                    worker = workers.get(next[0]++ % workers.size());
                }
                return worker.claim(5);
            });
            List<ClaimedMessage> won = claims.stream().flatMap(List::stream).toList();
            assertThat(won).hasSize(1);
            assertThat(won.getFirst().leaseToken()).isNotEqualTo(firstToken);
            assertThat(row(id)).containsEntry("attempts", 2).containsEntry("lease_token", won.getFirst().leaseToken());
        }
    }

    /** A real lease of one second runs out by the database clock, without any help from the test. */
    @Test
    void aRealLeaseRunsOut() throws Exception {
        // with mail on, a lease must last 12 SMTP operation timeouts; this instance sends SMS only
        OutboundProperties base = properties("test-a", Duration.ofSeconds(1), RETRY);
        Instance shortLease = remote(new OutboundProperties(base.keys(), base.activeKey(), base.defaultTtl(), base.maxTtl(),
                base.mail(), new OutboundProperties.Sms(true), base.worker(), base.retry(), base.cleanup()), 2);
        UUID id = local().enqueueCommitted(sms("real-lease"));
        ClaimedMessage dead = shortLease.claim(5).getFirst();
        assertThat(shortLease.claim(5)).isEmpty();
        await(() -> !shortLease.claim(5).isEmpty(), Duration.ofSeconds(10), "the lease to run out");
        assertThat(row(id)).containsEntry("attempts", 2);
        assertThat(row(id).get("lease_token")).isNotEqualTo(dead.leaseToken());
    }

    /** The cleanup runs while workers claim and send: it deletes old finished rows only, and nothing gets stuck. */
    @Test
    void cleanupRunsAlongsideTheWorkers() throws Exception {
        Instance producer = local();
        List<UUID> old = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            UUID id = producer.enqueueCommitted(email("old-" + i));
            old.add(id);
        }
        for (ClaimedMessage claimed : producer.claim(20)) {
            producer.processor().deliver(claimed);
        }
        jdbc.update("update outbound_message set finished_at = now() - interval '31 days', created_at = now() - interval '32 days', "
                + "expires_at = now() - interval '31 days' + interval '1 second' where id = any(?)", (Object) old.toArray(UUID[]::new));
        Set<UUID> live = new HashSet<>();
        for (int i = 0; i < 20; i++) {
            live.add(producer.enqueueCommitted(sms("live-" + i)));
        }
        // the live ones look old too: only being finished makes a row deletable
        jdbc.update("update outbound_message set created_at = now() - interval '40 days' where id = any(?)", (Object) live.toArray(UUID[]::new));

        List<Instance> workers = instances(2);
        Instance cleaner = remote(defaults(), 2);
        OutboundCleanup cleanup = new OutboundCleanup(cleaner.store(), defaults());
        int[] next = {0};
        java.util.concurrent.atomic.AtomicInteger sent = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicInteger deleted = new java.util.concurrent.atomic.AtomicInteger();
        together(4, () -> {
            int me;
            synchronized (next) {
                me = next[0]++;
            }
            if (me >= 2) {
                for (int i = 0; i < 5; i++) {
                    deleted.addAndGet(cleanup.removeFinished());
                }
                return null;
            }
            Instance worker = workers.get(me);
            List<ClaimedMessage> batch;
            while (!(batch = worker.claim(3)).isEmpty()) {
                for (ClaimedMessage message : batch) {
                    worker.processor().deliver(message);
                    sent.incrementAndGet();
                }
            }
            return null;
        });
        assertThat(sent.get()).isEqualTo(20);
        assertThat(deleted.get()).isGreaterThanOrEqualTo(20);
        assertThat(jdbc.queryForObject("select count(*) from outbound_message where id = any(?)", Integer.class,
                (Object) old.toArray(UUID[]::new))).isZero();
        assertThat(jdbc.queryForObject("select count(*) from outbound_message where id = any(?) and status = 'SENT'", Integer.class,
                (Object) live.toArray(UUID[]::new))).isEqualTo(20);
    }

    /** What was queued before a restart is read and sent by a fresh application with the same keys. */
    @Test
    void messagesSurviveARestart() {
        UUID id;
        {
            Instance before = remote(defaults(), 2);
            id = before.enqueueCommitted(email("restart"));
        }
        closeEverything();
        Instance after = remote(defaults(), 2);
        assertThat(after.processor().deliver(after.claim(5).getFirst())).isEqualTo("SENT");
        assertThat(after.sender().emails).extracting(EmailSender.Email::messageId).containsExactly(id);
        assertThat(after.sender().emails.peek().body()).startsWith("Код для входа: 123456");
    }

    /**
     * Audit F4: the worker is stopped between its claim and the start of the send. The messages go back unsent, due
     * at once, their attempt not counted, instead of waiting out a lease as a lost attempt.
     */
    @Test
    void aWorkerStoppedAfterItsClaimGivesTheMessagesBack() throws Exception {
        Instance app = local();
        UUID first = app.enqueueCommitted(email("stop-1"));
        UUID second = app.enqueueCommitted(email("stop-2"));
        OutboundWorker[] worker = new OutboundWorker[1];
        OutboundProcessor stopsAfterClaim = new OutboundProcessor(app.properties(), new OutboundCipher(app.properties()),
                app.store(), new RetryPolicy(RETRY), app.sender(), app.sender()) {
            @Override
            List<ClaimedMessage> claim(int limit) {
                List<ClaimedMessage> claimed = super.claim(limit);
                try {
                    worker[0].destroy();
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
                return claimed;
            }
        };
        worker[0] = new OutboundWorker(stopsAfterClaim, new OutboundProperties.Worker(true, Duration.ofSeconds(1), 2,
                Duration.ofMinutes(2)));
        worker[0].poll();
        for (UUID id : List.of(first, second)) {
            assertThat(row(id)).containsEntry("status", "PENDING").containsEntry("attempts", 0).containsEntry("lease_token", null);
            assertThat(millisUntilDue(id)).isLessThanOrEqualTo(0L);
        }
        assertThat(app.sender().sends()).isZero();
        assertThat(app.claim(10)).extracting(ClaimedMessage::id).containsExactlyInAnyOrder(first, second);
    }

    /** The background worker itself: it never sends more at once than its threads, and stops cleanly. */
    @Test
    void theWorkerKeepsToItsConcurrency() throws Exception {
        Instance app = local();
        Set<UUID> queued = new HashSet<>();
        for (int i = 0; i < 6; i++) {
            queued.add(app.enqueueCommitted(email("worker-" + i)));
        }
        OutboundWorker worker = new OutboundWorker(app.processor(), new OutboundProperties.Worker(true, Duration.ofSeconds(1), 2,
                Duration.ofMinutes(2)));
        app.sender().hold();
        worker.poll();
        worker.poll();
        await(() -> app.sender().arrived() == 2, Duration.ofSeconds(30), "two sends in flight");
        assertThat(jdbc.queryForObject("select count(*) from outbound_message where id = any(?) and status = 'PROCESSING'",
                Integer.class, (Object) queued.toArray(UUID[]::new))).as("claims only what it can send now").isEqualTo(2);
        app.sender().release();
        await(() -> {
            worker.poll();
            return jdbc.queryForObject("select count(*) from outbound_message where id = any(?) and status = 'SENT'",
                    Integer.class, (Object) queued.toArray(UUID[]::new)) == 6;
        }, Duration.ofSeconds(30), "all six sent");
        assertThat(app.sender().maxInFlight()).isEqualTo(2);
        worker.destroy();
        UUID afterStop = app.enqueueCommitted(email("after-stop"));
        worker.poll();
        assertThat(status(afterStop)).as("a stopped worker claims nothing").isEqualTo("PENDING");
    }
}
