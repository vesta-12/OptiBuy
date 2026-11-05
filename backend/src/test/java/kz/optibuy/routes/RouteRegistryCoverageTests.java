package kz.optibuy.routes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import kz.optibuy.IntegrationTestSupport;

/** The check that fails the build when a new route is not in the registry. */
class RouteRegistryCoverageTests extends IntegrationTestSupport {

    @Autowired
    ApplicationContext context;

    private RouteCoverage.Discovery discovered() {
        return RouteCoverage.discover(context.getBeansOfType(RequestMappingHandlerMapping.class).values());
    }

    @Test
    void everyRouteOfTheApplicationIsInTheRegistryAndTheOtherWayRound() {
        assertThat(RouteCoverage.problems(discovered(), RouteRegistry.ALL)).isEmpty();
    }

    /** The comparison would be empty and green if discovery found nothing. */
    @Test
    void discoveryReallySeesTheApplication() {
        assertThat(discovered().routes()).extracting(RouteKey::toString)
                .containsExactlyInAnyOrder(
                        "GET /api/auth/csrf", "POST /api/auth/register", "POST /api/auth/login", "GET /api/auth/me",
                        "POST /api/organizations", "GET /api/organizations",
                        "GET /api/organizations/{organizationId}", "PATCH /api/organizations/{organizationId}",
                        "GET /api/organizations/{organizationId}/members", "POST /api/organizations/{organizationId}/members",
                        "DELETE /api/organizations/{organizationId}/members/{membershipId}");
    }

    /** A route of this kind would not be in RequestMappingHandlerMapping at all. */
    @Test
    void noRoutesAreDefinedAnotherWay() {
        assertThat(context.getBeansOfType(RouterFunction.class)).isEmpty();
    }

    /** The one route left out of the registry, so it must not be a way in. */
    @Test
    void theErrorPageCannotBeRequestedDirectly() throws Exception {
        newClient().get("/error").andExpect(status().isUnauthorized());
        registerAndLogin("direct-error").client().get("/error").andExpect(status().isForbidden());
    }

    /** No staff routes exist before B1-11, and until then this path must give nothing away. */
    @Test
    void theAdminPathIsClosed() throws Exception {
        newClient().get("/api/admin/products").andExpect(status().isUnauthorized());
        registerAndLogin("admin-path").client().get("/api/admin/products")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }
}
