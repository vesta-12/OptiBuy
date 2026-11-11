package kz.optibuy.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** {@code V003__idempotency.sql} on real PostgreSQL 18: on top of existing data, and the rules of its table. */
class IdempotencyMigrationTests {

    private static final String USER = "00000000-0000-0000-0000-00000000000a";
    private static final String FINGERPRINT = "'\\x" + "00".repeat(32) + "'::bytea";

    private FreshDatabase database;

    @BeforeEach
    void createDatabase() throws SQLException {
        database = FreshDatabase.create();
    }

    private static String key(String status, String operation, String fingerprint, String expires) {
        return """
                INSERT INTO idempotency_key (id, user_id, operation, idempotency_key, request_fingerprint, response_status,
                    created_at, expires_at)
                VALUES ('%s', '%s', '%s', '%s', %s, %s, now(), %s)""".formatted(UUID.randomUUID(), USER, operation,
                UUID.randomUUID(), fingerprint, status, expires);
    }

    private static String validKey() {
        return key("201", "procurement.checkout", FINGERPRINT, "now() + interval '1 day'");
    }

    @Test
    void itAppliesOnTopOfADatabaseWithDataAndKeepsTheData() throws SQLException {
        database.flyway().target("2").load().migrate();
        database.execute("INSERT INTO user_account VALUES ('%s', 'a@example.com', 'hash', 'Name', now(), now(), 0)".formatted(USER));

        database.flyway().load().migrate();

        assertThat(database.query("SELECT version, success FROM flyway_schema_history WHERE version = '003'"))
                .containsExactly("003|t");
        assertThat(database.query("SELECT email FROM user_account")).containsExactly("a@example.com");
        assertThat(database.query("SELECT count(*) FROM idempotency_key")).containsExactly("0");
        assertThat(database.query("""
                SELECT indexdef FROM pg_indexes WHERE tablename = 'idempotency_key' ORDER BY indexname"""))
                .anyMatch(index -> index.contains("(expires_at)"))
                .anyMatch(index -> index.contains("UNIQUE") && index.contains("(user_id, operation, idempotency_key)"));
    }

    @Test
    void aValidKeyIsAcceptedAndAnEmptyResponseIsAllowed() throws SQLException {
        database.flyway().load().migrate();

        database.execute(validKey());
        database.execute(key("204", "test.ping", FINGERPRINT, "now() + interval '1 day'"));

        assertThat(database.query("SELECT count(*) FROM idempotency_key")).containsExactly("2");
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', textBlock = """
            a failure is not saved            | 409  | procurement.checkout | 32 | now() + interval '1 day' | 23514
            a redirect is not saved           | 302  | procurement.checkout | 32 | now() + interval '1 day' | 23514
            an operation without a module     | 201  | checkout             | 32 | now() + interval '1 day' | 23514
            an operation in capitals          | 201  | Procurement.Checkout | 32 | now() + interval '1 day' | 23514
            a fingerprint that is not SHA-256 | 201  | procurement.checkout | 31 | now() + interval '1 day' | 23514
            an expiry before the creation     | 201  | procurement.checkout | 32 | now() - interval '1 day' | 23514
            """)
    void theTableRejects(String rule, String status, String operation, int fingerprintBytes, String expires, String sqlState)
            throws SQLException {
        database.flyway().load().migrate();
        String fingerprint = "'\\x" + "00".repeat(fingerprintBytes) + "'::bytea";

        assertThatThrownBy(() -> database.execute(key(status, operation, fingerprint, expires)))
                .as(rule).isInstanceOfSatisfying(SQLException.class, e -> assertThat(e.getSQLState()).isEqualTo(sqlState));
    }

    @Test
    void theSameKeyOfTheSameUserAndOperationIsUnique() throws SQLException {
        database.flyway().load().migrate();
        String key = UUID.randomUUID().toString();
        String insert = """
                INSERT INTO idempotency_key (id, user_id, operation, idempotency_key, request_fingerprint, response_status,
                    created_at, expires_at) VALUES (gen_random_uuid(), '%s', '%s', '%s', %s, 201, now(), now() + interval '1 day')""";
        database.execute(insert.formatted(USER, "procurement.checkout", key, FINGERPRINT));
        // another user or another operation may use the same text
        database.execute(insert.formatted(UUID.randomUUID(), "procurement.checkout", key, FINGERPRINT));
        database.execute(insert.formatted(USER, "catalog.import", key, FINGERPRINT));

        assertThatThrownBy(() -> database.execute(insert.formatted(USER, "procurement.checkout", key, FINGERPRINT)))
                .isInstanceOfSatisfying(SQLException.class, e -> assertThat(e.getSQLState()).isEqualTo("23505"));
    }

    /** The claim is inserted without a response; the transaction may not commit until the response is saved. */
    @Test
    void aClaimedKeyCannotCommitWithoutAResponse() throws SQLException {
        database.flyway().load().migrate();
        String claim = key("NULL", "procurement.checkout", FINGERPRINT, "now() + interval '1 day'");

        try (Connection connection = database.connect(); Statement statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            statement.execute(claim);
            assertThatThrownBy(connection::commit)
                    .isInstanceOfSatisfying(SQLException.class, e -> assertThat(e.getSQLState()).isEqualTo("23514"));
        }
        assertThat(database.query("SELECT count(*) FROM idempotency_key")).containsExactly("0");

        try (Connection connection = database.connect(); Statement statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            statement.execute(claim);
            statement.execute("UPDATE idempotency_key SET response_status = 201");
            connection.commit();
        }
        assertThat(database.query("SELECT response_status FROM idempotency_key")).containsExactly("201");
    }
}
