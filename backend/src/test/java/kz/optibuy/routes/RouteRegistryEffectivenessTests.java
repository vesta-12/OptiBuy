package kz.optibuy.routes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.http.HttpMethod.DELETE;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
    static class TwoBodies {
        @PostMapping(path = "/api/upload", consumes = "application/json")
        void json() {
        }

        @PostMapping(path = "/api/upload", consumes = "multipart/form-data")
        void multipart() {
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
                .singleElement().asString().startsWith("mapped by params or headers");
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

    /** One entry cannot speak for two handlers, whatever tells them apart. The contract has routes with multipart. */
    @Test
    void twoHandlersOnOneRouteAreFound() {
        assertThat(RouteCoverage.problems(discover(TwoBodies.class), List.of(authenticated(POST, "/api/upload"))))
                .singleElement().asString().startsWith("two handlers share POST /api/upload");
    }

    /** Taken from the routes the contract has: the name of a variable must not decide what gets checked. */
    @ParameterizedTest(name = "{0} {1}")
    @CsvSource({
        "AUTHENTICATED, /api/admin/products",
        "PUBLIC,        /api/admin/products",
        "AUTHENTICATED, /api/organizations/{organizationId}/orders",
        "AUTHENTICATED, /api/organizations/{id}/orders",
        "PUBLIC,        /api/organizations/{id}",
        "AUTHENTICATED, /api/org/{organizationId}/x",
        "ORGANIZATION,  /api/organizations/{id}/invitations/{organizationId}",
        "ORGANIZATION,  /api/orders",
        "AUTHENTICATED, /api/auth/sessions/{id}",
        "AUTHENTICATED, /api/auth/me/identities/{method}",
        "PUBLIC,        /api/invitations/{token}",
        "STAFF,         /api/things",
        "AUTHENTICATED, /internal",
        "AUTHENTICATED, /api/files/**",
        "AUTHENTICATED, /api/files/{*path}",
    })
    void aRouteCannotBeRegisteredAsSomethingEasier(RouteAccess access, String template) {
        Permission permission = access == RouteAccess.ORGANIZATION ? Permission.ORGANIZATION_READ : null;
        RouteEntry wrong = new RouteEntry(GET, template, access, permission, 200, w -> RouteRequest.of(template), false, false, false, Set.of(), "version");

        assertThat(RouteCoverage.problems(new RouteCoverage.Discovery(Set.of(new RouteKey(GET, template)), List.of()), List.of(wrong))).isNotEmpty();
    }

    /** An inner object would hide behind the outer one, which is refused first. */
    @Test
    void twoNestedObjectsAreFound() {
        RouteEntry entry = RouteEntry.organization(GET, "/api/organizations/{orgId}/carts/{cartId}/items/{itemId}", Permission.ORGANIZATION_READ, 200, w -> RouteRequest.of("/x"));

        assertThat(RouteCoverage.problems(new RouteCoverage.Discovery(Set.of(entry.key()), List.of()), List.of(entry)))
                .singleElement().asString().startsWith("two nested objects");
    }

    @Test
    void twoOrganizationsInOnePathAreFound() {
        RouteEntry entry = RouteEntry.organization(GET, "/api/organizations/{organizationId}/links/{orgId}", Permission.ORGANIZATION_READ, 200, w -> RouteRequest.of("/x"));

        assertThat(RouteCoverage.problems(new RouteCoverage.Discovery(Set.of(entry.key()), List.of()), List.of(entry)))
                .singleElement().asString().startsWith("two organizations in one path");
    }

    /** A product of the common catalog belongs to nobody, and that is said out loud. */
    @Test
    void aSharedObjectIsAllowedOnlyByName() {
        RouteEntry reference = RouteEntry.authenticated(GET, "/api/reference/categories/{categoryId}", 200, w -> RouteRequest.of("/x")).sharedObject("categoryId");
        RouteEntry otherName = RouteEntry.authenticated(GET, "/api/reference/categories/{categoryId}", 200, w -> RouteRequest.of("/x")).sharedObject("productId");
        RouteCoverage.Discovery served = new RouteCoverage.Discovery(Set.of(reference.key()), List.of());

        assertThat(RouteCoverage.problems(served, List.of(reference))).isEmpty();
        assertThat(RouteCoverage.problems(served, List.of(otherName))).isNotEmpty();
    }

    @Test
    void aRouteWithoutAVersionHasToSayWhy() {
        assertThatThrownBy(() -> authenticated(HttpMethod.PATCH, "/api/x").withoutVersion(" ")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theRightClassPasses() {
        RouteEntry nested = new RouteEntry(DELETE, "/api/organizations/{orgId}/invitations/{id}", RouteAccess.ORGANIZATION,
                Permission.MEMBERS_MANAGE, 204, w -> RouteRequest.of("/x"), false, false, false, Set.of(), "version");

        assertThat(RouteCoverage.problems(new RouteCoverage.Discovery(Set.of(nested.key()), List.of()), List.of(nested))).isEmpty();
    }

    @Test
    void anEntryWithoutARequestOrWithAMisplacedPermissionIsFound() {
        RouteCoverage.Discovery served = new RouteCoverage.Discovery(Set.of(new RouteKey(GET, "/api/open")), List.of());
        RouteEntry noRequest = RouteEntry.authenticated(GET, "/api/open", 200, null);
        RouteEntry noPermission = new RouteEntry(GET, "/api/organizations/{orgId}", RouteAccess.ORGANIZATION, null, 200, w -> RouteRequest.of("/x"), true, false, false, Set.of(), "version");
        RouteEntry publicWithPermission = new RouteEntry(GET, "/api/open", RouteAccess.PUBLIC, Permission.ORGANIZATION_READ, 200, w -> RouteRequest.of("/x"), false, false, false, Set.of(), "version");

        assertThat(RouteCoverage.problems(served, List.of(noRequest))).containsExactly("no valid request: GET /api/open");
        assertThat(RouteCoverage.problems(served, List.of(noPermission))).anyMatch(problem -> problem.startsWith("ORGANIZATION without a permission"));
        assertThat(RouteCoverage.problems(served, List.of(publicWithPermission))).containsExactly("a permission only means something inside an organization: GET /api/open");
    }

    @Test
    void aFilterRouteThatAControllerServesIsFound() {
        RouteEntry wrong = authenticated(GET, "/api/things").handledByFilter();

        assertThat(RouteCoverage.problems(discover(Things.class), List.of(wrong, authenticated(POST, "/api/things"))))
                .containsExactly("marked as handled by a filter, but a controller serves it: GET /api/things");
    }
}
