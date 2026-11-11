package kz.optibuy.shared.idempotency;

import idempotencyprobe.IdempotencyProbe;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import javax.sql.DataSource;

import com.zaxxer.hikari.HikariDataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;

import kz.optibuy.ApiClient;
import kz.optibuy.IntegrationTestSupport;

/**
 * Common ground of the idempotency integration tests. They all share one context: the probe operations, a cleanup
 * batch of 3 rows so that a few rows already need several batches, and a waiting limit of 15 seconds, far longer
 * than any test holds a request, so that a slow machine cannot turn a wait into a timeout. The timeout itself is
 * tested with 3 seconds in {@link IdempotencyWaitTimeoutTests}.
 */
@Import(IdempotencyProbe.class)
@TestPropertySource(properties = {"optibuy.idempotency.cleanup.batch-size=3", "optibuy.idempotency.wait-timeout=PT15S"})
abstract class IdempotencyTestSupport extends IntegrationTestSupport {

    static final String KEY = IdempotencyKey.HEADER;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    IdempotencyProbe.Gate gate;

    @Autowired
    IdempotencyProbe.Notes notes;

    @Autowired
    DataSource dataSource;

    TestUser owner;
    UUID organization;
    private final List<ExecutorService> executors = new ArrayList<>();

    @BeforeEach
    void createOwnerAndOrganization() throws Exception {
        owner = registerAndLogin("idempotency");
        organization = createOrganization(owner, "Idempotency cafe", "CAFE");
        gate.close();
        gate.open();
    }

    @AfterEach
    void releaseEverything() {
        gate.open();
        executors.forEach(ExecutorService::shutdownNow);
    }

    static String notesUri(String strategy, UUID organization) {
        return IdempotencyProbe.BASE + "/" + strategy + "/organizations/" + organization + "/notes";
    }

    String notesUri() {
        return notesUri("real", organization);
    }

    static Map<String, Object> note(String text) {
        return Map.of("text", text, "hold", false, "fail", false, "crash", false);
    }

    static Map<String, Object> held(String text) {
        return Map.of("text", text, "hold", true, "fail", false, "crash", false);
    }

    static String newKey() {
        return UUID.randomUUID().toString();
    }

    static ResultActions post(ApiClient client, String key, String uri, Object body) throws Exception {
        return client.withHeader(KEY, key).post(uri, body);
    }

    /** A client of its own (jar, headers) on the same session, with its CSRF token already fetched. */
    static ApiClient ownClient(TestUser user) throws Exception {
        ApiClient copy = user.client().copyOfSession();
        copy.get("/api/auth/csrf").andExpect(status().isOk());
        return copy;
    }

    int keyRows(UUID userId) {
        return jdbc.queryForObject("select count(*) from idempotency_key where user_id = ?", Integer.class, userId);
    }

    int noteCount() {
        return notes.count(organization);
    }

    /** Runs a request on another thread and returns its response when asked. */
    Future<MockHttpServletResponse> inBackground(Callable<ResultActions> request) {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        executors.add(executor);
        return executor.submit(() -> request.call().andReturn().getResponse());
    }

    static MockHttpServletResponse await(Future<MockHttpServletResponse> response) throws Exception {
        return response.get(IdempotencyProbe.PATIENCE.toSeconds(), TimeUnit.SECONDS);
    }

    /**
     * A connection outside the pool of the application, to watch the database while every pooled connection may be
     * busy. Requests that wait for another transaction's key wait for its transaction id, which {@code pg_locks}
     * shows live as a lock that is not granted.
     */
    final class Observer implements AutoCloseable {

        private final Connection connection;

        Observer() throws SQLException {
            HikariDataSource pool = dataSource.unwrap(HikariDataSource.class);
            this.connection = DriverManager.getConnection(pool.getJdbcUrl(), pool.getUsername(), pool.getPassword());
        }

        int transactionWaiters() {
            try (Statement statement = connection.createStatement();
                    ResultSet result = statement.executeQuery(
                            "select count(*) from pg_locks where locktype = 'transactionid' and not granted")) {
                result.next();
                return result.getInt(1);
            } catch (SQLException e) {
                throw new IllegalStateException(e);
            }
        }

        @Override
        public void close() throws SQLException {
            connection.close();
        }
    }

    static void awaitTrue(String what, BooleanSupplier condition) {
        long deadline = System.nanoTime() + IdempotencyProbe.PATIENCE.toNanos();
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            try {
                Thread.sleep(5);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError(e);
            }
        }
        throw new AssertionError("Never happened, so this run proves nothing: " + what);
    }
}
