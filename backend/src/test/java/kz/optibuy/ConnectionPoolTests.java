package kz.optibuy;

import static org.assertj.core.api.Assertions.assertThat;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.zaxxer.hikari.HikariDataSource;

/** The limit of TestcontainersConfiguration must reach the contexts, or the tests run out of connections again. */
class ConnectionPoolTests extends IntegrationTestSupport {

    @Autowired
    DataSource dataSource;

    @Test
    void theTestContextsUseASmallPool() throws java.sql.SQLException {
        assertThat(dataSource.unwrap(HikariDataSource.class).getMaximumPoolSize()).isEqualTo(TestcontainersConfiguration.POOL_SIZE);
    }

    /** Room for every cached context and the extra connections of a few tests, with a margin. */
    @Test
    void theDatabaseHasRoomForAllContexts() {
        int contexts = 30;
        assertThat(contexts * TestcontainersConfiguration.POOL_SIZE).isLessThan(TestcontainersConfiguration.MAX_CONNECTIONS);
    }
}
