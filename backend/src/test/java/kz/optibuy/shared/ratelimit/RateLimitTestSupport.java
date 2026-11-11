package kz.optibuy.shared.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;

import com.zaxxer.hikari.HikariDataSource;

import kz.optibuy.IntegrationTest;
import kz.optibuy.shared.api.ApiException;

/**
 * Builds limiters with policies of the test's own (unique names, so tests never share a counter) on the shared
 * PostgreSQL. A limiter on its own pool stands for another instance of the application: the only thing two
 * instances share is the database.
 */
@IntegrationTest
abstract class RateLimitTestSupport {

    static final String SECRET = RateLimitPropertiesTests.SECRET;
    static final RateLimitProperties.Cleanup NO_CLEANUP = new RateLimitProperties.Cleanup(false, Duration.ofMinutes(15), 3);

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PlatformTransactionManager transactions;

    @Autowired
    DataSource dataSource;

    private final List<HikariDataSource> pools = new ArrayList<>();

    /** The tests here count in day windows; none of them may straddle midnight UTC (audit finding F2). */
    @org.junit.jupiter.api.BeforeEach
    void notAtTheEndOfADayWindow() throws InterruptedException {
        awaitRoomInWindow(jdbc, Duration.ofDays(1), Duration.ofMinutes(2));
    }

    @AfterEach
    void closePools() {
        pools.forEach(HikariDataSource::close);
        pools.clear();
    }

    /**
     * Windows are aligned to the clock (as in production), so a test whose requests straddle a window boundary would
     * see its count split in two. If less than {@code room} is left of the current window, wait for the next one.
     */
    static void awaitRoomInWindow(JdbcTemplate jdbc, Duration window, Duration room) throws InterruptedException {
        long left = jdbc.queryForObject("""
                select (extract(epoch from date_bin(? * interval '1 millisecond', clock_timestamp(), timestamptz '2000-01-01 00:00:00+00')
                    + ? * interval '1 millisecond' - clock_timestamp()) * 1000)::bigint""", Long.class, window.toMillis(), window.toMillis());
        if (left < room.toMillis()) {
            Thread.sleep(left + 100);
        }
    }

    static String policyName(String label) {
        return "t-" + label + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    static RateLimitProperties properties(Duration lockTimeout, Map<String, RateLimitProperties.Policy> policies) {
        return new RateLimitProperties(SECRET, List.of(), lockTimeout, policies, NO_CLEANUP);
    }

    RateLimiter limiter(Map<String, RateLimitProperties.Policy> policies) {
        return new RateLimiter(properties(Duration.ofSeconds(2), policies), jdbc, transactions);
    }

    /** Another instance: its own pool of {@code size} connections to the same database. */
    RateLimiter instance(int size, Duration lockTimeout, Map<String, RateLimitProperties.Policy> policies) {
        HikariDataSource own = pool(size);
        return new RateLimiter(properties(lockTimeout, policies), new JdbcTemplate(own), new DataSourceTransactionManager(own));
    }

    HikariDataSource pool(int size) {
        HikariDataSource shared = unwrapPool();
        HikariDataSource own = new HikariDataSource();
        own.setJdbcUrl(shared.getJdbcUrl());
        own.setUsername(shared.getUsername());
        own.setPassword(shared.getPassword());
        own.setMaximumPoolSize(size);
        own.setMinimumIdle(size);
        pools.add(own);
        return own;
    }

    private HikariDataSource unwrapPool() {
        try {
            return dataSource.unwrap(HikariDataSource.class);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    /** {@code true} if admitted; a refusal must be exactly the {@code 429} of the contract. */
    static boolean tryAcquire(RateLimiter limiter, RateLimiter.Subject... subjects) {
        try {
            limiter.acquire(subjects);
            return true;
        } catch (ApiException e) {
            assertThat(e.getStatus().value()).isEqualTo(429);
            return false;
        }
    }

    static long retryAfterSeconds(RateLimiter limiter, RateLimiter.Subject... subjects) {
        try {
            limiter.acquire(subjects);
        } catch (ApiException e) {
            assertThat(e.getStatus().value()).isEqualTo(429);
            return Long.parseLong(e.getHeaders().get("Retry-After"));
        }
        throw new AssertionError("expected 429");
    }

    Integer hits(String policy) {
        List<Integer> rows = jdbc.queryForList("select hits from rate_limit_counter where policy = ?", Integer.class, policy);
        assertThat(rows).hasSizeLessThanOrEqualTo(1);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** Milliseconds until the end of the policy's current window, by the database clock. */
    long remainingMillis(String policy) {
        return jdbc.queryForObject("""
                select (extract(epoch from max(expires_at) - clock_timestamp()) * 1000)::bigint
                from rate_limit_counter where policy = ?""", Long.class, policy);
    }

    /**
     * A connection outside every pool, to watch {@code pg_locks}: a request waiting for another transaction's
     * counter row waits for that transaction's id, and the requests queued behind it for the row's tuple lock.
     */
    final class Observer implements AutoCloseable {

        private final Connection connection;

        Observer() throws SQLException {
            HikariDataSource shared = unwrapPool();
            this.connection = DriverManager.getConnection(shared.getJdbcUrl(), shared.getUsername(), shared.getPassword());
        }

        int transactionWaiters() {
            try (Statement statement = connection.createStatement();
                    ResultSet result = statement.executeQuery(
                            "select count(distinct pid) from pg_locks where locktype in ('transactionid', 'tuple') and not granted")) {
                result.next();
                return result.getInt(1);
            } catch (SQLException e) {
                throw new IllegalStateException(e);
            }
        }

        void awaitWaiters(int expected) throws InterruptedException {
            long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
            while (transactionWaiters() < expected) {
                if (System.nanoTime() > deadline) {
                    throw new AssertionError("only " + transactionWaiters() + " of " + expected + " requests are waiting");
                }
                Thread.sleep(5);
            }
        }

        @Override
        public void close() throws SQLException {
            connection.close();
        }
    }

    /** A transaction of its own on a connection outside every pool, kept open until {@link #close}. */
    final class Holder implements AutoCloseable {

        final Connection connection;

        Holder() throws SQLException {
            HikariDataSource shared = unwrapPool();
            connection = DriverManager.getConnection(shared.getJdbcUrl(), shared.getUsername(), shared.getPassword());
            connection.setAutoCommit(false);
        }

        void execute(String sql) throws SQLException {
            try (Statement statement = connection.createStatement()) {
                statement.execute(sql);
            }
        }

        void commit() throws SQLException {
            connection.commit();
        }

        @Override
        public void close() throws SQLException {
            if (!connection.getAutoCommit()) {
                connection.rollback();
            }
            connection.close();
        }
    }
}
