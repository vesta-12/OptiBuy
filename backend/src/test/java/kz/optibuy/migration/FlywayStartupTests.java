package kz.optibuy.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.SQLException;
import java.util.List;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationState;
import org.flywaydb.core.api.configuration.Configuration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.Banner;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext;

import kz.optibuy.OptiBuyApplication;

/**
 * The real application against a database it has not seen yet, started and stopped twice, the way a
 * deployment restarts it. Started by hand because a Spring test context would stay cached and open.
 */
@ExtendWith(OutputCaptureExtension.class)
class FlywayStartupTests {

    private static final String HISTORY = "SELECT * FROM flyway_schema_history ORDER BY installed_rank";
    private static final String TABLES = "SELECT tablename FROM pg_tables WHERE schemaname = 'public' ORDER BY 1";

    private FreshDatabase database;

    @BeforeEach
    void createDatabase() throws SQLException {
        database = FreshDatabase.create();
    }

    @Test
    void theApplicationCreatesTheSchemaOnItsFirstStart(CapturedOutput output) throws Exception {
        try (ServletWebServerApplicationContext context = start()) {
            assertThat(database.query("SELECT success FROM flyway_schema_history")).isNotEmpty().containsOnly("t");
            assertThat(database.tableExists("user_account")).isTrue();
            assertThat(database.tableExists("spring_session")).isTrue();
            assertThat(csrfStatus(context)).isEqualTo(200);
        }
        // Flyway's own warning for a server version it has not been verified with (Database.class)
        assertThat(output).contains("(PostgreSQL 18.").doesNotContain("newer than the version Flyway has been verified with");
    }

    @Test
    void aRestartRunsNothingAgainAndKeepsTheData() throws Exception {
        List<String> history;
        try (ServletWebServerApplicationContext context = start()) {
            history = database.query(HISTORY);
            database.execute("INSERT INTO organization VALUES (gen_random_uuid(), 'Kept', 'CAFE', now(), now(), 0)");
        }

        try (ServletWebServerApplicationContext context = start()) {
            assertThat(database.query(HISTORY)).isEqualTo(history);
            assertThat(database.query("SELECT name FROM organization")).containsExactly("Kept");
            assertThat(context.getBean(Flyway.class).info().pending()).isEmpty();
            assertThat(context.getBean(Flyway.class).validateWithResult().validationSuccessful).isTrue();
            assertThat(csrfStatus(context)).isEqualTo(200);
        }
    }

    /** A database left by the Liquibase era must be recreated knowingly, not silently adopted. */
    @Test
    void theApplicationRefusesADatabaseWithTablesButNoFlywayHistory() throws Exception {
        database.execute("CREATE TABLE databasechangelog (id varchar(255))");
        database.execute("CREATE TABLE user_account (id uuid PRIMARY KEY)");
        List<String> tables = database.query(TABLES);

        assertThatThrownBy(this::start).hasStackTraceContaining("non-empty schema");

        assertThat(database.query(TABLES)).isEqualTo(tables);
    }

    @Test
    void theApplicationDoesNotRelaxTheMigrationRules() throws Exception {
        try (ServletWebServerApplicationContext context = start()) {
            Configuration flyway = context.getBean(Flyway.class).getConfiguration();

            assertThat(flyway.getLocations()).extracting(Object::toString).containsExactly("classpath:db/migration");
            assertThat(flyway.isValidateOnMigrate()).isTrue();
            assertThat(flyway.isBaselineOnMigrate()).isFalse();
            assertThat(flyway.isOutOfOrder()).isFalse();
            assertThat(flyway.isCleanDisabled()).isTrue();
            // Only a newer database may be ignored (an older build after a rollback), nothing else.
            assertThat(flyway.getIgnoreMigrationPatterns()).hasSize(1);
            assertThat(flyway.getIgnoreMigrationPatterns()[0].matchesMigration(true, MigrationState.FUTURE_SUCCESS)).isTrue();
            assertThat(flyway.getIgnoreMigrationPatterns()[0].matchesMigration(true, MigrationState.MISSING_SUCCESS)).isFalse();
        }
    }

    @Test
    void noLiquibaseRunsAtStartup() throws Exception {
        try (ServletWebServerApplicationContext context = start()) {
            assertThat(context.containsBean("liquibase")).isFalse();
            assertThat(database.tableExists("databasechangelog")).isFalse();
        }
    }

    private ServletWebServerApplicationContext start() {
        return (ServletWebServerApplicationContext) new SpringApplicationBuilder(OptiBuyApplication.class)
                .bannerMode(Banner.Mode.OFF)
                .registerShutdownHook(false)
                .run("--spring.datasource.url=" + database.url(),
                        "--spring.datasource.username=" + FreshDatabase.user(),
                        "--spring.datasource.password=" + FreshDatabase.password(),
                        "--server.port=0",
                        "--management.server.port=0");
    }

    private static int csrfStatus(ServletWebServerApplicationContext context) throws Exception {
        URI uri = URI.create("http://localhost:" + context.getWebServer().getPort() + "/api/auth/csrf");
        try (HttpClient http = HttpClient.newHttpClient()) {
            return http.send(HttpRequest.newBuilder(uri).GET().build(), HttpResponse.BodyHandlers.discarding()).statusCode();
        }
    }
}
