package kz.optibuy.migration;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * A new, empty database for one migration test. The tests here need what the shared integration
 * test database cannot give them: nothing migrated yet, and freedom to break it on purpose.
 */
final class FreshDatabase {

    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:18-alpine"));

    private static final AtomicInteger NEXT = new AtomicInteger();

    static {
        POSTGRES.start();
    }

    private final String url;

    private FreshDatabase(String url) {
        this.url = url;
    }

    static FreshDatabase create() throws SQLException {
        String name = "migration_test_" + NEXT.incrementAndGet();
        try (Connection admin = DriverManager.getConnection(POSTGRES.getJdbcUrl(), user(), password());
                Statement statement = admin.createStatement()) {
            statement.execute("CREATE DATABASE " + name);
        }
        return new FreshDatabase("jdbc:postgresql://%s:%d/%s".formatted(
                POSTGRES.getHost(), POSTGRES.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT), name));
    }

    static String user() {
        return POSTGRES.getUsername();
    }

    static String password() {
        return POSTGRES.getPassword();
    }

    String url() {
        return url;
    }

    /** Flyway on this database, on the production migrations (see the tests for other locations). */
    FluentConfiguration flyway() {
        return Flyway.configure().dataSource(url, user(), password()).locations("classpath:db/migration");
    }

    Connection connect() throws SQLException {
        return DriverManager.getConnection(url, user(), password());
    }

    void execute(String sql) throws SQLException {
        try (Connection connection = connect(); Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    /** All rows, with their columns joined by {@code |}. */
    List<String> query(String sql) throws SQLException {
        List<String> rows = new ArrayList<>();
        try (Connection connection = connect();
                Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery(sql)) {
            int columns = result.getMetaData().getColumnCount();
            while (result.next()) {
                List<String> values = new ArrayList<>();
                for (int column = 1; column <= columns; column++) {
                    values.add(result.getString(column));
                }
                rows.add(String.join("|", values));
            }
        }
        return rows;
    }

    boolean tableExists(String name) throws SQLException {
        return !query("SELECT 1 FROM pg_tables WHERE schemaname = 'public' AND tablename = '" + name + "'").isEmpty();
    }
}
