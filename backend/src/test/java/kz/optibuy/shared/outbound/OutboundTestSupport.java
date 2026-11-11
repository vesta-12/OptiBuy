package kz.optibuy.shared.outbound;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.zaxxer.hikari.HikariDataSource;

import kz.optibuy.IntegrationTest;
import kz.optibuy.shared.i18n.ApiLanguages;

/**
 * Common ground of the queue's integration tests on the shared PostgreSQL. Queues, processors and senders are built
 * here with the settings of each test; a processor on its own connection pool stands for another instance of the
 * application, which shares nothing with this one but the database.
 * <p>
 * Every test starts by finishing the messages other tests left waiting, so that a claim sees only its own. Lease
 * expiry is mostly simulated by moving {@code due_at} into the past ({@link #expireLease}); one test waits for a real
 * one-second lease.
 */
@IntegrationTest
abstract class OutboundTestSupport {

    static final String KEYS = "test-a:MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=,"
            + "test-b:ZmVkY2JhOTg3NjU0MzIxMGZlZGNiYTk4NzY1NDMyMTA=";
    static final OutboundProperties.Retry RETRY = new OutboundProperties.Retry(3, Duration.ofSeconds(30),
            Duration.ofMinutes(15), 0.2);

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PlatformTransactionManager transactions;

    @Autowired
    DataSource dataSource;

    private final List<HikariDataSource> pools = new ArrayList<>();
    private final List<ExecutorService> executors = new ArrayList<>();

    @BeforeEach
    void finishLeftovers() {
        jdbc.update("""
                update outbound_message set status = 'FAILED', failure = 'TEST_RESET', key_id = null, payload = null,
                    lease_token = null, due_at = null, finished_at = now()
                where status in ('PENDING', 'PROCESSING')""");
    }

    @AfterEach
    void closeEverything() {
        executors.forEach(ExecutorService::shutdownNow);
        executors.clear();
        pools.forEach(HikariDataSource::close);
        pools.clear();
    }

    static OutboundProperties properties(String activeKey, Duration lease, OutboundProperties.Retry retry) {
        return properties(KEYS, activeKey, lease, retry);
    }

    static OutboundProperties properties(String keys, String activeKey, Duration lease, OutboundProperties.Retry retry) {
        return new OutboundProperties(keys, activeKey, Duration.ofHours(1), Duration.ofDays(1),
                new OutboundProperties.Mail(false, null, Duration.ofSeconds(10)), new OutboundProperties.Sms(false),
                new OutboundProperties.Worker(false, Duration.ofSeconds(1), 2, lease), retry,
                new OutboundProperties.Cleanup(false, Duration.ofHours(1), Duration.ofDays(30), 3));
    }

    /** Both channels on: the queue under test sends through the fake senders of the test. */
    static OutboundProperties enabled(OutboundProperties base) {
        return new OutboundProperties(base.keys(), base.activeKey(), base.defaultTtl(), base.maxTtl(),
                new OutboundProperties.Mail(true, "noreply@optibuy.test", Duration.ofSeconds(1)),
                new OutboundProperties.Sms(true), base.worker(), base.retry(), base.cleanup());
    }

    static OutboundProperties defaults() {
        return enabled(properties("test-a", Duration.ofMinutes(2), RETRY));
    }

    /** One application: its queue, its processor and its senders, on the given connections. */
    record Instance(OutboundProperties properties, OutboundMessages queue, OutboundStore store, OutboundProcessor processor,
            FakeSender sender, JdbcTemplate jdbc, PlatformTransactionManager transactions) {

        UUID enqueueCommitted(OutboundMessage message) {
            return new TransactionTemplate(transactions).execute(status -> queue.enqueue(message));
        }

        List<ClaimedMessage> claim(int limit) {
            return processor.claim(limit);
        }
    }

    /** The application under test, on the shared pool and transaction manager (JPA). */
    Instance local(OutboundProperties properties) {
        return instance(properties, jdbc, transactions, store -> store);
    }

    Instance local() {
        return local(defaults());
    }

    /** Another application: its own pool of {@code size} connections to the same database. */
    Instance remote(OutboundProperties properties, int size) {
        HikariDataSource own = pool(size);
        return instance(properties, new JdbcTemplate(own), new DataSourceTransactionManager(own), store -> store);
    }

    Instance instance(OutboundProperties properties, JdbcTemplate jdbc, PlatformTransactionManager transactions,
            Function<OutboundStore, OutboundStore> wrap) {
        OutboundCipher cipher = new OutboundCipher(properties);
        OutboundStore store = wrap.apply(new OutboundStore(jdbc, transactions));
        FakeSender sender = new FakeSender();
        OutboundProcessor processor = new OutboundProcessor(properties, cipher, store,
                new RetryPolicy(properties.retry(), () -> 0.5), sender, sender);
        return new Instance(properties, new OutboundMessages(properties, cipher, store), store, processor, sender, jdbc,
                transactions);
    }

    HikariDataSource pool(int size) {
        HikariDataSource shared = sharedPool();
        HikariDataSource own = new HikariDataSource();
        own.setJdbcUrl(shared.getJdbcUrl());
        own.setUsername(shared.getUsername());
        own.setPassword(shared.getPassword());
        own.setMaximumPoolSize(size);
        own.setMinimumIdle(size);
        pools.add(own);
        return own;
    }

    HikariDataSource sharedPool() {
        try {
            return dataSource.unwrap(HikariDataSource.class);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A connection of no pool, for a test that holds locks or watches {@code pg_locks}. */
    Connection rawConnection() throws SQLException {
        HikariDataSource shared = sharedPool();
        return DriverManager.getConnection(shared.getJdbcUrl(), shared.getUsername(), shared.getPassword());
    }

    ExecutorService threads(int count) {
        ExecutorService executor = Executors.newFixedThreadPool(count);
        executors.add(executor);
        return executor;
    }

    static OutboundMessage email(String label) {
        return OutboundMessage.email(label + "-" + UUID.randomUUID() + "@example.test", "Тема " + label,
                "Код для входа: 123456 (" + label + ")", ApiLanguages.RU, "test.email", null);
    }

    static OutboundMessage sms(String label) {
        return OutboundMessage.sms("+7701" + String.format("%07d", Math.floorMod(label.hashCode(), 10_000_000)),
                "Kod: 654321 " + label, ApiLanguages.KK, "test.sms", null);
    }

    Map<String, Object> row(UUID id) {
        return jdbc.queryForMap("select * from outbound_message where id = ?", id);
    }

    String status(UUID id) {
        return jdbc.queryForObject("select status from outbound_message where id = ?", String.class, id);
    }

    /** The lease (or the pause before a retry) is over, by the database clock: the message is due now. */
    void makeDue(UUID id) {
        assertThat(jdbc.update("update outbound_message set due_at = now() - interval '1 second' where id = ? and due_at is not null", id))
                .isEqualTo(1);
    }

    void expireLease(UUID id) {
        assertThat(status(id)).isEqualTo("PROCESSING");
        makeDue(id);
    }

    /** Milliseconds from now until the message is due, by the database clock. */
    long millisUntilDue(UUID id) {
        return jdbc.queryForObject("select (extract(epoch from due_at - clock_timestamp()) * 1000)::bigint "
                + "from outbound_message where id = ?", Long.class, id);
    }

    static void await(BooleanSupplier condition, Duration limit, String what) throws InterruptedException {
        long deadline = System.nanoTime() + limit.toNanos();
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("timed out waiting for " + what);
            }
            Thread.sleep(20);
        }
    }

    /**
     * A provider that records what it got and answers from a script ({@link #answer}), {@code Accepted} once the
     * script is used up. {@link #hold()} makes the next sends wait at a gate until {@link #release()}, so a test
     * can act while a send is in flight.
     */
    static final class FakeSender implements EmailSender, SmsSender {

        final ConcurrentLinkedQueue<EmailSender.Email> emails = new ConcurrentLinkedQueue<>();
        final ConcurrentLinkedQueue<SmsSender.Sms> texts = new ConcurrentLinkedQueue<>();
        private final ConcurrentLinkedQueue<Object> script = new ConcurrentLinkedQueue<>();
        private volatile CountDownLatch gate = new CountDownLatch(0);
        private final AtomicInteger inFlight = new AtomicInteger();
        private final AtomicInteger maxInFlight = new AtomicInteger();
        private final AtomicInteger arrived = new AtomicInteger();

        /** A {@link SendResult} to answer, or a {@link RuntimeException} to throw. */
        FakeSender answer(Object... results) {
            script.addAll(List.of(results));
            return this;
        }

        void hold() {
            gate = new CountDownLatch(1);
        }

        void release() {
            gate.countDown();
        }

        int arrived() {
            return arrived.get();
        }

        int maxInFlight() {
            return maxInFlight.get();
        }

        int sends() {
            return emails.size() + texts.size();
        }

        @Override
        public SendResult send(EmailSender.Email email) {
            emails.add(email);
            return respond();
        }

        @Override
        public SendResult send(SmsSender.Sms sms) {
            texts.add(sms);
            return respond();
        }

        private SendResult respond() {
            int now = inFlight.incrementAndGet();
            maxInFlight.accumulateAndGet(now, Math::max);
            arrived.incrementAndGet();
            try {
                if (!gate.await(60, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("the test never released the sender");
                }
                Object next = script.poll();
                if (next instanceof RuntimeException failure) {
                    throw failure;
                }
                return next == null ? new SendResult.Accepted("ref-" + UUID.randomUUID()) : (SendResult) next;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            } finally {
                inFlight.decrementAndGet();
            }
        }
    }
}
