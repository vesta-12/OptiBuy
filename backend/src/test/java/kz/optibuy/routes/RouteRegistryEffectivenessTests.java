package kz.optibuy.routes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.HttpMethod.DELETE;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockServletContext;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.context.support.GenericWebApplicationContext;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import kz.optibuy.identity.Permission;

/** A green registry would mean nothing if the comparison could not fail. Here it runs on wrong input. */
class RouteRegistryEffectivenessTests {

    private static RouteCoverage.Discovery discover(Class<?>... controllers) {
        GenericWebApplicationContext context = new GenericWebApplicationContext(new MockServletContext());
        for (Class<?> controller : controllers) {
            context.registerBean(controller);
        }
        context.refresh();
        RequestMappingHandlerMapping mapping = new RequestMappingHandlerMapping();
        mapping.setApplicationContext(context);
        mapping.afterPropertiesSet();
        return RouteCoverage.discover(List.of(mapping));
    }

    private static RouteEntry authenticated(HttpMethod method, String template) {
        return RouteEntry.authenticated(method, template, 200, w -> RouteRequest.of(template));
    }

    @Controller
    static class Things {
        @GetMapping("/api/things")
        void list() {
        }

        @PostMapping("/api/things")
        void create() {
        }
    }

    @Controller
    static class AnyMethod {
        @RequestMapping("/api/any")
        void any() {
        }
    }

    @Controller
    static class ByParameter {
        @GetMapping(path = "/api/filtered", params = "admin=true")
        void forAdmins() {
        }
    }

    @Controller
    static class TwoPaths {
        @GetMapping({"/api/one", "/api/two"})
        void both() {
        }
    }

    @Controller
    static class ErrorImpostor {
        @RequestMapping("/error")
        void impostor() {
        }
    }

    @Test
    void aCompleteRegistryHasNoProblems() {
        assertThat(RouteCoverage.problems(discover(Things.class),
                List.of(authenticated(GET, "/api/things"), authenticated(POST, "/api/things")))).isEmpty();
    }

    @Test
    void aNewRouteWithoutAnEntryIsFound() {
        assertThat(RouteCoverage.problems(discover(Things.class), List.of(authenticated(GET, "/api/things"))))
                .containsExactly("not in the registry. Add it to RouteRegistry with a valid request: POST /api/things");
    }

    @Test
    void anEntryForTheWrongMethodIsFoundBothWays() {
        assertThat(RouteCoverage.problems(discover(Things.class),
                List.of(authenticated(GET, "/api/things"), authenticated(DELETE, "/api/things"))))
                .containsExactlyInAnyOrder(
                        "in the registry, but nothing serves it. Remove the entry or check the method: DELETE /api/things",
                        "not in the registry. Add it to RouteRegistry with a valid request: POST /api/things");
    }

    @Test
    void aStaleEntryIsFound() {
        assertThat(RouteCoverage.problems(discover(Things.class), List.of(authenticated(GET, "/api/things"),
                authenticated(POST, "/api/things"), authenticated(GET, "/api/removed"))))
                .containsExactly("in the registry, but nothing serves it. Remove the entry or check the method: GET /api/removed");
    }

    @Test
    void aDuplicateEntryIsFound() {
        assertThat(RouteCoverage.problems(discover(Things.class), List.of(authenticated(GET, "/api/things"),
                authenticated(GET, "/api/things"), authenticated(POST, "/api/things"))))
                .containsExactly("registered twice: GET /api/things");
    }

    @Test
    void aMappingForEveryMethodIsFound() {
        assertThat(RouteCoverage.problems(discover(AnyMethod.class), List.of()))
                .singleElement().asString().startsWith("mapped without an HTTP method");
    }

    @Test
    void routesThatDifferOnlyByAParameterAreFound() {
        assertThat(RouteCoverage.problems(discover(ByParameter.class), List.of(authenticated(GET, "/api/filtered"))))
                .singleElement().asString().startsWith("two mappings could share this path");
    }

    @Test
    void everyPathOfAMappingCounts() {
        assertThat(discover(TwoPaths.class).routes()).extracting(RouteKey::toString)
                .containsExactlyInAnyOrder("GET /api/one", "GET /api/two");
    }

    /** Only the real error controller is left out, not whatever sits on that path. */
    @Test
    void anotherControllerOnTheErrorPathIsNotExcluded() {
        assertThat(RouteCoverage.problems(discover(ErrorImpostor.class), List.of()))
                .singleElement().asString().startsWith("mapped without an HTTP method");
    }

    @Test
    void aRouteCannotBeRegisteredAsSomethingEasier() {
        RouteEntry adminAsLoggedIn = authenticated(GET, "/api/admin/products");
        RouteEntry organizationAsLoggedIn = authenticated(GET, "/api/organizations/{organizationId}/orders");
        RouteEntry staffElsewhere = RouteEntry.staff(GET, "/api/things", 200, w -> RouteRequest.of("/api/things"));
        RouteEntry noPermission = RouteEntry.organization(GET, "/api/organizations/{organizationId}/orders", null, 200,
                w -> RouteRequest.of("/x"));
        RouteEntry nestedWithoutIdor = RouteEntry.organization(GET, "/api/organizations/{organizationId}/orders/{orderId}",
                Permission.ORGANIZATION_READ, 200, w -> RouteRequest.of("/x"));
        RouteEntry publicWithPermission = new RouteEntry(GET, "/api/open", RouteAccess.PUBLIC, Permission.ORGANIZATION_READ, 200,
                w -> RouteRequest.of("/api/open"), null, false, false);
        RouteEntry noFixture = RouteEntry.authenticated(GET, "/api/empty", 200, null);
        RouteEntry outsideApi = authenticated(GET, "/internal");

        RouteCoverage.Discovery nothing = new RouteCoverage.Discovery(Set.of(), List.of());
        for (RouteEntry wrong : List.of(adminAsLoggedIn, organizationAsLoggedIn, staffElsewhere, noPermission, nestedWithoutIdor,
                publicWithPermission, noFixture, outsideApi)) {
            assertThat(RouteCoverage.problems(nothing, List.of(wrong))).as(wrong.toString())
                    .anyMatch(problem -> !problem.startsWith("in the registry, but nothing serves it"));
        }
    }

    @Test
    void aFilterRouteThatAControllerServesIsFound() {
        RouteEntry wrong = authenticated(GET, "/api/things").handledByFilter();

        assertThat(RouteCoverage.problems(discover(Things.class), List.of(wrong, authenticated(POST, "/api/things"))))
                .containsExactly("marked as handled by a filter, but a controller serves it: GET /api/things");
    }
}
