package kz.optibuy.routes;

import java.util.List;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import kz.optibuy.IntegrationTestSupport;

/** Every entry of the registry through the real filter chain, on real sessions and real CSRF. */
class RouteAccessMatrixTests extends IntegrationTestSupport {

    static List<RouteEntry> routes() {
        return RouteRegistry.ALL;
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("routes")
    void routeKeepsItsPromises(RouteEntry entry) {
        RouteChecks.check(entry, new MockMvcTransport(mockMvc, json));
    }
}
