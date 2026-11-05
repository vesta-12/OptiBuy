package kz.optibuy;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * One PostgreSQL 18 container for the whole test JVM. It is started once, in a static
 * initializer, and handed to every Spring context that imports this configuration (different test
 * classes can need different contexts, but never need a second database).
 * Flyway migrations run against it exactly as in production.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    /**
     * Every cached context keeps its own pool for the whole JVM, and there are a dozen contexts. With the default
     * of 10 they took 91 of the 100 connections PostgreSQL allows, so the next test context would have failed
     * with "too many clients" somewhere else. Four connections are enough: the most any test asks for at once
     * is the race in OrganizationVersionTests, and its requests wait for a connection rather than fail.
     */
    static final int POOL_SIZE = 4;
    static final int MAX_CONNECTIONS = 200;

    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse("postgres:18-alpine"))
                    // the command replaces the default of the module, which also turns fsync off for speed
                    .withCommand("postgres", "-c", "max_connections=" + MAX_CONNECTIONS, "-c", "fsync=off");

    static {
        POSTGRES.start();
    }

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgresContainer() {
        return POSTGRES;
    }

    @Bean
    DynamicPropertyRegistrar smallConnectionPool() {
        return registry -> {
            registry.add("spring.datasource.hikari.maximum-pool-size", () -> POOL_SIZE);
            registry.add("spring.datasource.hikari.minimum-idle", () -> 1);
        };
    }
}
