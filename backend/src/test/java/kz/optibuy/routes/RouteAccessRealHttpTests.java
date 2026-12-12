package kz.optibuy.routes;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import jakarta.servlet.ServletContext;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import kz.optibuy.TestcontainersConfiguration;
import kz.optibuy.sourcing.SourcingTestConfiguration;
import tools.jackson.databind.json.JsonMapper;

/** The same checks on a real Tomcat, with real sockets and cookies. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "management.server.port=0")
@Import({TestcontainersConfiguration.class, SourcingTestConfiguration.class})
class RouteAccessRealHttpTests {

    private static final String[] SERVLETS = {"dispatcherServlet"};
    /**
     * {@code requestBodyLimitFilter} (B0-08) answers by itself, but only {@code 413} to an oversized body on any path; it
     * opens nothing and is covered by {@code RequestBodyLimitTests} and {@code RateLimitRealHttpTests}.
     */
    private static final String[] FILTERS = {"characterEncodingFilter", "formContentFilter", "requestContextFilter",
        "springSessionRepositoryFilter", "springSecurityFilterChain", "webMvcObservationFilter",
        "Tomcat WebSocket (JSR356) Filter", "requestBodyLimitFilter",
        // B0-10: sets X-Request-Id and logs the request; it never answers by itself
        "requestLogFilter"};

    @LocalServerPort
    int port;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcTemplate jdbc;

    /** The check of PUT /api/admin/settings hides the test data for callers who may not change it back; the row is shared by all tests. */
    @AfterEach
    void showTestDataAgain() {
        jdbc.update("update platform_setting set show_demo_data = true where id = 1 and not show_demo_data");
    }

    @Autowired
    ServletContext servletContext;

    static List<RouteEntry> routes() {
        return RouteRegistry.ALL;
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("routes")
    void routeKeepsItsPromises(RouteEntry entry) {
        RouteChecks.check(entry, new RealHttpTransport(port, json), new DatabaseState(jdbc));
    }

    /** A servlet or a filter that answers by itself is a route nothing here can see, so adding one has to be a decision. */
    @Test
    void noRoutesHideInServletsOrFilters() {
        assertThat(servletContext.getServletRegistrations().keySet()).containsExactlyInAnyOrder(SERVLETS);
        assertThat(servletContext.getFilterRegistrations().keySet()).containsExactlyInAnyOrder(FILTERS);
    }
}
