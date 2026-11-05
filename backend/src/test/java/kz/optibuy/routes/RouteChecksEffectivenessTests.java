package kz.optibuy.routes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.http.HttpMethod.DELETE;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.PATCH;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

import kz.optibuy.IntegrationTestSupport;
import kz.optibuy.identity.AuthenticatedUser;
import kz.optibuy.identity.OrganizationAccess;
import kz.optibuy.identity.Permission;
import kz.optibuy.shared.api.ApiException;

/**
 * The matrix on deliberately broken controllers and fixtures, which exist only in this test. It must
 * catch each of them for the reason it is broken, and must pass a correct controller, or it proves nothing.
 */
@Import(RouteChecksEffectivenessTests.Probes.class)
class RouteChecksEffectivenessTests extends IntegrationTestSupport {

    private static final String BASE = "/api/test-routes/{organizationId}/";

    private static RouteEntry probe(String name, Permission permission) {
        return RouteEntry.organization(PATCH, BASE + name, permission, 200,
                w -> RouteRequest.of("/api/test-routes/" + w.organization + "/" + name, Map.of("text", "ok")));
    }

    private RouteTransport transport() {
        return new MockMvcTransport(mockMvc, json);
    }

    private void caught(RouteEntry entry, String reason) {
        assertThatThrownBy(() -> RouteChecks.check(entry, transport()))
                .isInstanceOf(AssertionError.class).hasMessageContaining(reason);
    }

    // ---------------------------------------------------------------- the control

    @Test
    void aCorrectRoutePasses() {
        assertThatCode(() -> RouteChecks.check(probe("correct", Permission.ORGANIZATION_UPDATE), transport())).doesNotThrowAnyException();
    }

    // ---------------------------------------------------------------- broken controllers

    @Test
    void aRouteWithoutAnyCheckIsCaught() {
        caught(probe("no-check", Permission.ORGANIZATION_UPDATE), "outsider: expected 404 NOT_FOUND, got 200");
    }

    @Test
    void aRouteThatRevealsAForeignOrganizationIsCaught() {
        caught(probe("forbidden-for-outsiders", Permission.ORGANIZATION_UPDATE), "outsider: expected 404 NOT_FOUND, got 403 ACCESS_DENIED");
    }

    @Test
    void aRouteThatIgnoresThePermissionIsCaught() {
        caught(probe("no-permission-check", Permission.ORGANIZATION_UPDATE), "member without the permission, MEMBER: expected 403 ACCESS_DENIED, got 200");
    }

    @Test
    void aRouteThatWritesBeforeRefusingIsCaught() {
        caught(probe("writes-then-refuses", Permission.ORGANIZATION_UPDATE), "refused, but the state changed");
    }

    @Test
    void aRouteThatAnswersSuccessAndDoesNothingIsCaught() {
        caught(probe("does-nothing", Permission.ORGANIZATION_UPDATE), "answered success but changed nothing");
    }

    // ---------------------------------------------------------------- broken fixtures

    /** Without the positive control, this 400 could pass for a refusal. */
    @Test
    void anInvalidBodyIsNotMistakenForARefusal() {
        RouteEntry invalidBody = RouteEntry.organization(PATCH, BASE + "needs-body", Permission.ORGANIZATION_UPDATE, 200,
                w -> RouteRequest.of("/api/test-routes/" + w.organization + "/needs-body", Map.of("text", "")));

        caught(invalidBody, "positive control, OWNER: expected 200, got 400");
    }

    /** Without the positive control, this 404 would look just like isolation. */
    @Test
    void aMissingObjectIsNotMistakenForIsolation() {
        RouteEntry missingObject = RouteEntry.organization(DELETE, "/api/organizations/{organizationId}/members/{membershipId}",
                Permission.MEMBERS_MANAGE, 204,
                w -> RouteRequest.of("/api/organizations/" + w.organization + "/members/" + UUID.randomUUID()));

        caught(missingObject, "positive control, OWNER: expected 204, got 404");
    }

    @Test
    void aStaleVersionInTheFixtureIsCaught() {
        RouteEntry stale = RouteEntry.organization(PATCH, "/api/organizations/{organizationId}", Permission.ORGANIZATION_UPDATE, 200,
                w -> RouteRequest.of("/api/organizations/" + w.organization, Map.of("name", "X", "version", 99)));

        caught(stale, "positive control, OWNER: expected 200, got 409");
    }

    @Test
    void aFixtureForAnotherRouteIsCaught() {
        RouteEntry otherRoute = RouteEntry.organization(GET, "/api/organizations/{organizationId}/members", Permission.MEMBERS_READ, 200,
                w -> RouteRequest.of("/api/organizations/" + w.organization));

        caught(otherRoute, "which is another route");
    }

    @Test
    void aFixtureAimedAtAnotherOrganizationIsCaught() {
        RouteEntry otherOrganization = RouteEntry.organization(GET, "/api/organizations/{organizationId}", Permission.ORGANIZATION_READ, 200,
                w -> RouteRequest.of("/api/organizations/" + w.outsiderOrganization));

        caught(otherOrganization, "must aim at the organization under test");
    }

    @Test
    void aWrongSuccessStatusIsCaught() {
        RouteEntry wrongStatus = RouteEntry.authenticated(GET, "/api/auth/me", 204, w -> RouteRequest.of("/api/auth/me"));

        caught(wrongStatus, "positive control, logged in: expected 204, got 200");
    }

    /** The guard against a 404 from a path nothing serves. If this stayed null, the guard would silently do nothing. */
    @Test
    void theTransportTellsWhichRouteAnswered() {
        RouteWorld world = new RouteWorld(transport());
        String template = "/api/organizations/{organizationId}";

        RouteTransport.Answer refused = world.outsider.call(GET, "/api/organizations/" + world.organization, null, RouteTransport.Csrf.VALID);
        RouteTransport.Answer noSuchRoute = world.outsider.call(GET, "/api/organizations/" + world.organization + "/nothing-here", null, RouteTransport.Csrf.VALID);

        assertThat(refused.status()).isEqualTo(404);
        assertThat(refused.matchedRoute()).isEqualTo(template);
        assertThat(noSuchRoute.status()).isEqualTo(404);
        assertThat(noSuchRoute.matchedRoute()).isNotEqualTo(template);
    }

    // ---------------------------------------------------------------- wrong classification

    @Test
    void aPublicRouteRegisteredAsProtectedIsCaught() {
        caught(RouteEntry.authenticated(GET, "/api/auth/csrf", 200, w -> RouteRequest.of("/api/auth/csrf")),
                "no session: expected 401 UNAUTHENTICATED, got 200");
    }

    @Test
    void aProtectedRouteRegisteredAsPublicIsCaught() {
        caught(RouteEntry.publicRoute(GET, "/api/auth/me", 200, w -> RouteRequest.of("/api/auth/me")),
                "positive control, no session: expected 200, got 401");
    }

    // ---------------------------------------------------------------- not built yet

    @Test
    void aStaffRouteCannotPassBeforeTheStaffModelExists() {
        caught(RouteEntry.staff(GET, "/api/admin/products", 200, w -> RouteRequest.of("/api/admin/products")), "B1-11");
    }

    @Test
    void aRouteLimitedByBranchCannotPassBeforeBranchScopeExists() {
        caught(RouteEntry.organization(GET, "/api/organizations/{organizationId}", Permission.ORGANIZATION_READ, 200,
                w -> RouteRequest.of("/api/organizations/" + w.organization)).limitedByBranchScope(), "B1-09");
    }

    // ---------------------------------------------------------------- the controllers

    @TestConfiguration(proxyBeanMethods = false)
    @Import(ProbeController.class)
    static class Probes {
    }

    record Text(@NotBlank String text) {
    }

    @RestController
    @RequestMapping("/api/test-routes/{organizationId}")
    static class ProbeController {

        private final OrganizationAccess access;
        private final JdbcTemplate jdbc;

        ProbeController(OrganizationAccess access, JdbcTemplate jdbc) {
            this.access = access;
            this.jdbc = jdbc;
        }

        private void write(UUID organization) {
            jdbc.update("update organization set updated_at = updated_at + interval '1 second' where id = ?", organization);
        }

        @PatchMapping("/correct")
        void correct(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId) {
            access.require(organizationId, user.id(), Permission.ORGANIZATION_UPDATE);
            write(organizationId);
        }

        @PatchMapping("/no-check")
        void noCheck(@PathVariable UUID organizationId) {
            write(organizationId);
        }

        @PatchMapping("/forbidden-for-outsiders")
        void forbiddenForOutsiders(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId) {
            try {
                access.require(organizationId, user.id(), Permission.ORGANIZATION_UPDATE);
            } catch (ApiException e) {
                throw ApiException.accessDenied();
            }
            write(organizationId);
        }

        @PatchMapping("/no-permission-check")
        void noPermissionCheck(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId) {
            access.require(organizationId, user.id(), Permission.ORGANIZATION_READ);
            write(organizationId);
        }

        @PatchMapping("/writes-then-refuses")
        void writesThenRefuses(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId) {
            write(organizationId);
            access.require(organizationId, user.id(), Permission.ORGANIZATION_UPDATE);
        }

        @PatchMapping("/does-nothing")
        void doesNothing(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId) {
            access.require(organizationId, user.id(), Permission.ORGANIZATION_UPDATE);
        }

        @PatchMapping("/needs-body")
        void needsBody(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId, @Valid @RequestBody Text body) {
            access.require(organizationId, user.id(), Permission.ORGANIZATION_UPDATE);
            write(organizationId);
        }
    }
}
