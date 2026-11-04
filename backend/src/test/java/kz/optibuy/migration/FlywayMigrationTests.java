package kz.optibuy.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.core.io.ClassPathResource;

/**
 * The two migrations carried over from Liquibase, on real PostgreSQL 18. {@code target("2")} keeps
 * these checks about V001 and V002 true when later migrations change the same tables.
 * <p>
 * {@code schema-baseline-v002.txt} is the output of {@code schema-catalog.sql} on a database that
 * Liquibase created from changesets 001 and 002, captured before the migrations moved to Flyway.
 */
class FlywayMigrationTests {

    private static final String UPPER = "2";

    private FreshDatabase database;

    @BeforeEach
    void createDatabase() throws SQLException {
        database = FreshDatabase.create();
    }

    // ---------------------------------------------------------------- applying

    @Test
    void theDatabaseIsPostgresql18() throws SQLException {
        assertThat(database.query("SHOW server_version_num").getFirst()).startsWith("18");
    }

    @Test
    void aCleanDatabaseGetsV001AndV002InOrder() throws SQLException {
        MigrateResult result = database.flyway().target(UPPER).load().migrate();

        assertThat(result.success).isTrue();
        assertThat(result.migrationsExecuted).isEqualTo(2);
        assertThat(database.query("SELECT version, script, success FROM flyway_schema_history ORDER BY installed_rank"))
                .containsExactly("001|V001__spring_session.sql|t", "002|V002__identity.sql|t");
    }

    @Test
    void theSchemaIsExactlyWhatLiquibaseCreated() throws Exception {
        database.flyway().target(UPPER).load().migrate();

        assertThat(database.query(resource("db/schema-catalog.sql")))
                .containsExactlyElementsOf(resource("db/schema-baseline-v002.txt").lines().toList());
    }

    @Test
    void noLiquibaseTablesAreCreated() throws SQLException {
        database.flyway().load().migrate();

        assertThat(database.tableExists("databasechangelog")).isFalse();
        assertThat(database.tableExists("databasechangeloglock")).isFalse();
    }

    // ---------------------------------------------------------------- repeating and validating

    @Test
    void aSecondRunAppliesNothingAndValidates() throws SQLException {
        Flyway flyway = database.flyway().load();
        flyway.migrate();
        List<String> history = database.query("SELECT * FROM flyway_schema_history ORDER BY installed_rank");

        MigrateResult second = database.flyway().load().migrate();

        assertThat(second.migrationsExecuted).isZero();
        assertThat(database.query("SELECT * FROM flyway_schema_history ORDER BY installed_rank")).isEqualTo(history);
        assertThat(flyway.validateWithResult().validationSuccessful).isTrue();
        assertThat(flyway.info().pending()).isEmpty();
    }

    @Test
    void editingAnAppliedMigrationFailsValidation(@TempDir Path dir) throws Exception {
        copyMigrations(dir);
        Flyway flyway = database.flyway().locations("filesystem:" + dir).load();
        flyway.migrate();

        Files.writeString(dir.resolve("V001__spring_session.sql"), "-- edited\n", StandardOpenOption.APPEND);

        assertThatThrownBy(database.flyway().locations("filesystem:" + dir).load()::validate)
                .isInstanceOf(FlywayException.class).hasMessageContaining("checksum");
    }

    /**
     * Only for a migration older than the newest one: Flyway treats a missing newest migration as
     * a "future" one, which is what lets an older build run on a newer database. Deleting that one
     * is caught by .github/scripts/check-migration-immutability.sh in CI.
     */
    @Test
    void deletingAnAppliedMigrationFailsValidation(@TempDir Path dir) throws Exception {
        copyMigrations(dir);
        database.flyway().locations("filesystem:" + dir).load().migrate();

        Files.delete(dir.resolve("V001__spring_session.sql"));

        assertThatThrownBy(database.flyway().locations("filesystem:" + dir).load()::validate)
                .isInstanceOf(FlywayException.class).hasMessageContaining("not resolved locally");
    }

    @Test
    void twoMigrationsWithTheSameVersionAreRefused(@TempDir Path dir) throws Exception {
        copyMigrations(dir);
        Files.writeString(dir.resolve("V002__from_another_branch.sql"), "CREATE TABLE collision (id uuid);\n");

        assertThatThrownBy(database.flyway().locations("filesystem:" + dir).load()::migrate)
                .isInstanceOf(FlywayException.class).hasMessageContaining("more than one migration");
        assertThat(database.tableExists("collision")).isFalse();
    }

    /** A database left by the Liquibase era must be recreated knowingly, not silently adopted. */
    @Test
    void aDatabaseWithTablesButNoFlywayHistoryIsRefused() throws SQLException {
        database.execute("CREATE TABLE databasechangelog (id varchar(255))");
        database.execute("CREATE TABLE user_account (id uuid PRIMARY KEY)");

        assertThatThrownBy(database.flyway().load()::migrate)
                .isInstanceOf(FlywayException.class).hasMessageContaining("non-empty schema");
        assertThat(database.tableExists("flyway_schema_history")).isFalse();
        assertThat(database.tableExists("organization")).isFalse();
    }

    // ---------------------------------------------------------------- constraints

    private static final String USER_A = "00000000-0000-0000-0000-00000000000a";
    private static final String ORG_A = "00000000-0000-0000-0000-0000000000a0";
    private static final String MEMBERSHIP_A = "00000000-0000-0000-0000-000000000a00";
    private static final String SESSION_A = "00000000-0000-0000-0000-00000000000b";

    private void migrateAndInsertValidRows() throws SQLException {
        database.flyway().target(UPPER).load().migrate();
        database.execute(user(USER_A, "a@example.com"));
        database.execute(organization(ORG_A, "Cafe", "CAFE"));
        database.execute(membership(MEMBERSHIP_A, ORG_A, USER_A, "OWNER"));
        database.execute("INSERT INTO spring_session VALUES ('%s', '%s', 1, 1, 1, 1, NULL)".formatted(SESSION_A, SESSION_A));
        database.execute("INSERT INTO spring_session_attributes VALUES ('%s', 'name', '\\x00')".formatted(SESSION_A));
    }

    /** The positive control for the rejections below: rows that follow the rules are accepted. */
    @Test
    void validRowsAreAccepted() throws SQLException {
        migrateAndInsertValidRows();

        assertThat(database.query("SELECT count(*) FROM organization_membership")).containsExactly("1");
        assertThat(database.query("SELECT count(*) FROM spring_session_attributes")).containsExactly("1");
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(textBlock = """
            duplicate e-mail,                 23505, USER_DUPLICATE_EMAIL
            e-mail with upper case,           23514, USER_UPPERCASE_EMAIL
            blank e-mail,                     23514, USER_BLANK_EMAIL
            no e-mail,                        23502, USER_NULL_EMAIL
            unknown organization type,        23514, ORG_BAD_TYPE
            blank organization name,          23514, ORG_BLANK_NAME
            membership in unknown org,        23503, MEMBERSHIP_UNKNOWN_ORG
            membership of unknown user,       23503, MEMBERSHIP_UNKNOWN_USER
            same member twice,                23505, MEMBERSHIP_DUPLICATE
            unknown role,                     23514, MEMBERSHIP_BAD_ROLE
            deleting org with members,        23503, DELETE_ORG_WITH_MEMBERS
            deleting user with memberships,   23503, DELETE_USER_WITH_MEMBERSHIPS
            duplicate session id,             23505, SESSION_DUPLICATE_ID
            attribute of unknown session,     23503, ATTRIBUTE_UNKNOWN_SESSION
            """)
    void theDatabaseRejects(String rule, String sqlState, Violation violation) throws SQLException {
        migrateAndInsertValidRows();

        assertThatThrownBy(() -> database.execute(violation.sql))
                .as(rule).isInstanceOfSatisfying(SQLException.class,
                        exception -> assertThat(exception.getSQLState()).isEqualTo(sqlState));
    }

    @Test
    void deletingASessionDeletesItsAttributes() throws SQLException {
        migrateAndInsertValidRows();

        database.execute("DELETE FROM spring_session WHERE primary_id = '" + SESSION_A + "'");

        assertThat(database.query("SELECT count(*) FROM spring_session_attributes")).containsExactly("0");
    }

    enum Violation {
        USER_DUPLICATE_EMAIL(user(random(), "a@example.com")),
        USER_UPPERCASE_EMAIL(user(random(), "B@example.com")),
        USER_BLANK_EMAIL(user(random(), "")),
        USER_NULL_EMAIL("INSERT INTO user_account VALUES ('%s', NULL, 'hash', 'Name', now(), now(), 0)".formatted(random())),
        ORG_BAD_TYPE(organization(random(), "Org", "BANK")),
        ORG_BLANK_NAME(organization(random(), "  ", "CAFE")),
        MEMBERSHIP_UNKNOWN_ORG(membership(random(), random(), USER_A, "OWNER")),
        MEMBERSHIP_UNKNOWN_USER(membership(random(), ORG_A, random(), "OWNER")),
        MEMBERSHIP_DUPLICATE(membership(random(), ORG_A, USER_A, "MEMBER")),
        MEMBERSHIP_BAD_ROLE(membership(random(), ORG_A, USER_A, "ADMIN")),
        DELETE_ORG_WITH_MEMBERS("DELETE FROM organization WHERE id = '%s'".formatted(ORG_A)),
        DELETE_USER_WITH_MEMBERSHIPS("DELETE FROM user_account WHERE id = '%s'".formatted(USER_A)),
        SESSION_DUPLICATE_ID("INSERT INTO spring_session VALUES ('%s', '%s', 1, 1, 1, 1, NULL)".formatted(random(), SESSION_A)),
        ATTRIBUTE_UNKNOWN_SESSION("INSERT INTO spring_session_attributes VALUES ('%s', 'name', '\\x00')".formatted(random()));

        final String sql;

        Violation(String sql) {
            this.sql = sql;
        }
    }

    private static String random() {
        return UUID.randomUUID().toString();
    }

    private static String user(String id, String email) {
        return "INSERT INTO user_account VALUES ('%s', '%s', 'hash', 'Name', now(), now(), 0)".formatted(id, email);
    }

    private static String organization(String id, String name, String type) {
        return "INSERT INTO organization VALUES ('%s', '%s', '%s', now(), now(), 0)".formatted(id, name, type);
    }

    private static String membership(String id, String organization, String user, String role) {
        return "INSERT INTO organization_membership VALUES ('%s', '%s', '%s', '%s', now())".formatted(id, organization, user, role);
    }

    // ---------------------------------------------------------------- helpers

    private static void copyMigrations(Path dir) throws IOException {
        for (String name : List.of("V001__spring_session.sql", "V002__identity.sql")) {
            Files.writeString(dir.resolve(name), resource("db/migration/" + name));
        }
    }

    private static String resource(String path) throws IOException {
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
