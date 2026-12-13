package kz.optibuy.routes;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import kz.optibuy.IntegrationTestSupport;

/** Every entry of the registry through the real filter chain, on real sessions and real CSRF. */
class RouteAccessMatrixTests extends IntegrationTestSupport {

    @Autowired
    JdbcTemplate jdbc;

    /** The check of PUT /api/admin/settings hides the test data for callers who may not change it back; the row is shared by all tests. */
    @AfterEach
    void showTestDataAgain() {
        jdbc.update("update platform_setting set show_demo_data = true where id = 1 and not show_demo_data");
    }

    static List<RouteEntry> routes() {
        return RouteRegistry.ALL;
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("routes")
    void routeKeepsItsPromises(RouteEntry entry) {
        RouteChecks.check(entry, new MockMvcTransport(mockMvc, json), new DatabaseState(jdbc));
    }
}
