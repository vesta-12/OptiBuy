package kz.optibuy.routes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.http.HttpMethod.DELETE;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.PATCH;
import static org.springframework.http.HttpMethod.POST;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

import kz.optibuy.IntegrationTestSupport;
import kz.optibuy.identity.AuthenticatedUser;
import kz.optibuy.identity.OrganizationAccess;
import kz.optibuy.identity.Permission;
import kz.optibuy.shared.api.ApiException;
import kz.optibuy.shared.api.VersionCheck;

/**
 * The matrix on deliberately broken controllers and fixtures, which exist only in this test. It must
 * catch each of them for the reason it is broken, and must pass a correct controller, or it proves nothing.
 */
@Import(RouteChecksEffectivenessTests.Probes.class)
class RouteChecksEffectivenessTests extends IntegrationTestSupport {

    @Autowired
    JdbcTemplate jdbc;

    private static final String BASE = "/api/test-routes/{organizationId}/";

    private static RouteEntry probe(HttpMethod method, String name, Permission permission) {
        return RouteEntry.organization(method, BASE + name, permission, 200,
                w -> RouteRequest.of("/api/test-routes/" + w.organization + "/" + name, method == GET ? null : Map.of("text", "ok")));
    }

    private static RouteEntry writing(String name) {
        return probe(POST, name, Permission.ORGANIZATION_UPDATE);
    }

    private static RouteEntry versioned(String name) {
        return RouteEntry.organization(PATCH, BASE + name, Permission.ORGANIZATION_UPDATE, 200,
                w -> RouteRequest.of("/api/test-routes/" + w.organization + "/" + name, Map.of("text", "ok", "version", w.organizationVersion())));
    }

    private static RouteEntry nested(String name) {
        return RouteEntry.organization(DELETE, BASE + name + "/{membershipId}", Permission.ORGANIZATION_UPDATE, 200,
                w -> RouteRequest.of("/api/test-routes/" + w.organization + "/" + name + "/" + w.removableMembership));
    }

    private RouteTransport transport() {
        return new MockMvcTransport(mockMvc, json);
    }

    private void check(RouteEntry entry) {
        RouteChecks.check(entry, transport(), new DatabaseState(jdbc));
    }

    private void caught(RouteEntry entry, String reason) {
        assertThatThrownBy(() -> check(entry)).isInstanceOf(AssertionError.class).hasMessageContaining(reason);
    }

    // ---------------------------------------------------------------- the controls: right routes pass

    @Test
    void aCorrectWriteOfOneMemberPasses() {
        assertThatCode(() -> check(writing("correct"))).doesNotThrowAnyException();
    }

    @Test
    void aCorrectVersionedChangePasses() {
        assertThatCode(() -> check(versioned("correct-versioned"))).doesNotThrowAnyException();
    }

    @Test
    void aCorrectReadPasses() {
        assertThatCode(() -> check(probe(GET, "correct-read", Permission.ORGANIZATION_READ))).doesNotThrowAnyException();
    }

    @Test
    void aCorrectNestedObjectPasses() {
        assertThatCode(() -> check(nested("correct-nested"))).doesNotThrowAnyException();
    }

    // ---------------------------------------------------------------- broken controllers

    @Test
    void aRouteWithoutAnyCheckIsCaught() {
        caught(writing("no-check"), "outsider: expected 404 NOT_FOUND, got 200");
    }

    @Test
    void aRouteThatRevealsAForeignOrganizationIsCaught() {
        caught(writing("forbidden-for-outsiders"), "outsider: expected 404 NOT_FOUND, got 403 ACCESS_DENIED");
    }

    @Test
    void aRouteThatIgnoresThePermissionIsCaught() {
        caught(writing("no-permission-check"), "member without the permission, MEMBER: expected 403 ACCESS_DENIED, got 200");
    }

    @Test
    void aRouteThatWritesBeforeRefusingIsCaught() {
        caught(writing("writes-then-refuses"), "refused, but the data changed");
    }

    /** The write is in a table that has nothing to do with the organization. */
    @Test
    void aWriteInAnotherTableBeforeRefusingIsCaught() {
        caught(writing("writes-elsewhere-then-refuses"), "refused, but the data changed");
    }

    @Test
    void aRouteThatAnswersSuccessAndDoesNothingIsCaught() {
        caught(writing("does-nothing"), "answered success but changed nothing");
    }

    @Test
    void aReadThatWritesIsCaught() {
        caught(probe(GET, "read-that-writes", Permission.ORGANIZATION_READ), "a read changed the data");
    }

    /** The IDOR: the membership is checked in the path, the object by its id alone. */
    @Test
    void anObjectLookedUpByItsIdAloneIsCaught() {
        caught(nested("idor"), "foreign membershipId through the outsider's own organization: expected 404 NOT_FOUND, got 200");
    }

    @Test
    void aForeignObjectThatCanBeToldFromAMissingOneIsCaught() {
        caught(nested("reveals-object"), "a foreign membershipId can be told from a missing one");
    }

    @Test
    void anAnswerWithDataOfAnotherOrganizationIsCaught() {
        caught(probe(GET, "leaks-other-organizations", Permission.ORGANIZATION_READ), "holds data of another organization");
    }

    @Test
    void aListOfAllOrganizationsForAnyLoggedInUserIsCaught() {
        RouteEntry leak = RouteEntry.authenticated(GET, "/api/test-routes-open/all-organizations", 200, w -> RouteRequest.of("/api/test-routes-open/all-organizations"));

        caught(leak, "holds data of another organization");
    }

    @Test
    void aRefusalThatNamesWhatItProtectsIsCaught() {
        caught(writing("refusal-names-the-organization"), "holds data of another organization");
    }

    @Test
    void aRouteThatRemembersARemovedMemberIsCaught() {
        caught(probe(GET, "remembers-members", Permission.ORGANIZATION_READ), "former member, in the same session: expected 404 NOT_FOUND, got 200");
    }

    /** This is the bug of B0-06 itself: the current row is loaded, and the old copy overwrites it. */
    @Test
    void aChangeThatIgnoresTheVersionIsCaught() {
        caught(versioned("ignores-version"), "with a stale version: expected 409 CONCURRENT_MODIFICATION, got 200");
    }

    @Test
    void aPatchWithoutAVersionInTheRequestIsCaught() {
        caught(probeWithoutVersion(), "asks for a version on PATCH and PUT");
    }

    @Test
    void aVersionFromTheFutureThatIsAcceptedIsCaught() {
        caught(versioned("accepts-a-higher-version"), "a version from the future: expected 409 CONCURRENT_MODIFICATION, got 200");
    }

    /** {@code cartVersion} of the contract: the same check under its own name. */
    @Test
    void aVersionUnderAnotherNameIsChecked() {
        RouteEntry named = RouteEntry.organization(PATCH, BASE + "correct-named-version", Permission.ORGANIZATION_UPDATE, 200,
                w -> RouteRequest.of("/api/test-routes/" + w.organization + "/correct-named-version", Map.of("cartVersion", w.organizationVersion())))
                .withVersionField("cartVersion");

        assertThatCode(() -> check(named)).doesNotThrowAnyException();
    }

    @Test
    void aVersionUnderAnotherNameIsNotIgnored() {
        RouteEntry named = RouteEntry.organization(PATCH, BASE + "ignores-named-version", Permission.ORGANIZATION_UPDATE, 200,
                w -> RouteRequest.of("/api/test-routes/" + w.organization + "/ignores-named-version", Map.of("cartVersion", w.organizationVersion())))
                .withVersionField("cartVersion");

        caught(named, "with a stale version: expected 409 CONCURRENT_MODIFICATION, got 200");
    }

    /** On a big database these pages would not hold the objects of the check, so a leak in the list would not show. */
    @ParameterizedTest
    @ValueSource(strings = {"page=0&size=20", "page=0&size=20&sort=name,desc", "page=0&size=20&sort=createdAt,asc", "page=3&size=20&sort=createdAt,desc",
        "size=20&sort=createdAt,desc", "page=0&q=x,desc"})
    void aListInAFixtureMustAskForTheNewestObjects(String query) {
        caught(RouteEntry.authenticated(GET, "/api/organizations", 200, w -> RouteRequest.of("/api/organizations?" + query)), "must ask for page 0 and sort by a date");
    }

    @Test
    void aListThatDoesNotHoldTheObjectsOfTheCheckIsCaught() {
        RouteEntry empty = RouteEntry.authenticated(GET, "/api/test-routes-open/empty-list", 200, w -> RouteRequest.of("/api/test-routes-open/empty-list"));

        caught(empty, "the list does not hold the objects of this check");
    }

    @Test
    void anAnswerWithTheDisplayNamesOfOtherPeopleIsCaught() {
        RouteEntry leak = RouteEntry.authenticated(GET, "/api/test-routes-open/all-people", 200, w -> RouteRequest.of("/api/test-routes-open/all-people"));

        caught(leak, "holds data of another organization");
    }

    @Test
    void aMembershipIdOfAnotherOrganizationInAnAnswerIsCaught() {
        RouteEntry leak = RouteEntry.authenticated(GET, "/api/test-routes-open/all-memberships", 200, w -> RouteRequest.of("/api/test-routes-open/all-memberships"));

        caught(leak, "holds data of another organization");
    }

    /** The common catalog: another organization reaching it is right, and the check is skipped by name only. */
    @Test
    void aSharedObjectIsNotTreatedAsForeign() {
        RouteEntry shared = RouteEntry.organization(GET, BASE + "products/{productId}", Permission.ORGANIZATION_READ, 200,
                w -> RouteRequest.of("/api/test-routes/" + w.organization + "/products/" + UUID.randomUUID()));

        caught(shared, "foreign productId through the outsider's own organization: expected 404 NOT_FOUND, got 200");
        assertThatCode(() -> check(shared.sharedObject("productId"))).doesNotThrowAnyException();
    }

    /** Marking one object as shared must not switch off the check of the other. */
    @Test
    void aSharedObjectDoesNotExcuseTheOtherOne() {
        RouteEntry entry = RouteEntry.organization(DELETE, BASE + "shared/{productId}/idor/{membershipId}", Permission.ORGANIZATION_UPDATE, 200,
                w -> RouteRequest.of("/api/test-routes/" + w.organization + "/shared/" + UUID.randomUUID() + "/idor/" + w.removableMembership))
                .sharedObject("productId");

        caught(entry, "foreign membershipId through the outsider's own organization: expected 404 NOT_FOUND, got 200");
    }

    private static RouteEntry probeWithoutVersion() {
        return RouteEntry.organization(PATCH, BASE + "patch-without-version", Permission.ORGANIZATION_UPDATE, 200,
                w -> RouteRequest.of("/api/test-routes/" + w.organization + "/patch-without-version", Map.of("text", "ok")));
    }

    @Test
    void aRouteThatEveryRoleMayChangeIsCaught() {
        caught(RouteEntry.organization(POST, BASE + "correct-read-permission", Permission.ORGANIZATION_READ, 200,
                w -> RouteRequest.of("/api/test-routes/" + w.organization + "/correct-read-permission")), "every role may change this");
    }

    // ---------------------------------------------------------------- broken fixtures

    /** Without the positive control, this 400 could pass for a refusal. */
    @Test
    void anInvalidBodyIsNotMistakenForARefusal() {
        RouteEntry invalidBody = RouteEntry.organization(POST, BASE + "needs-body", Permission.ORGANIZATION_UPDATE, 200,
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
    void aStaffRouteThatNothingServesIsCaught() {
        // D-32 built /api/admin/products; the operator's categories are not built yet
        caught(RouteEntry.staff(GET, "/api/admin/categories", 200, w -> RouteRequest.of("/api/admin/categories")),
                "positive control, operator: expected 200, got 404");
    }

    @Test
    void aRouteLimitedByBranchCannotPassBeforeBranchScopeExists() {
        caught(RouteEntry.organization(GET, "/api/organizations/{organizationId}", Permission.ORGANIZATION_READ, 200,
                w -> RouteRequest.of("/api/organizations/" + w.organization)).limitedByBranchScope(), "B1-09");
    }

    // ---------------------------------------------------------------- the controllers

    @TestConfiguration(proxyBeanMethods = false)
    @Import({ProbeController.class, OpenProbeController.class})
    static class Probes {
    }

    record Text(@NotBlank String text, Long version) {
    }

    @RestController
    @RequestMapping("/api/test-routes-open")
    static class OpenProbeController {

        private final JdbcTemplate jdbc;

        OpenProbeController(JdbcTemplate jdbc) {
            this.jdbc = jdbc;
        }

        @GetMapping("/empty-list")
        Map<String, List<String>> emptyList() {
            return Map.of("items", List.of());
        }

        @GetMapping("/all-people")
        List<String> allPeople() {
            return jdbc.queryForList("select display_name from user_account order by created_at desc limit 50", String.class);
        }

        @GetMapping("/all-memberships")
        List<String> allMemberships() {
            return jdbc.queryForList("select id::text from organization_membership order by created_at desc limit 50", String.class);
        }

        @GetMapping("/all-organizations")
        List<String> allOrganizations() {
            return jdbc.queryForList("select name from organization", String.class);
        }
    }

    @RestController
    @RequestMapping("/api/test-routes/{organizationId}")
    static class ProbeController {

        private final OrganizationAccess access;
        private final JdbcTemplate jdbc;
        private final Set<String> remembered = ConcurrentHashMap.newKeySet();

        ProbeController(OrganizationAccess access, JdbcTemplate jdbc) {
            this.access = access;
            this.jdbc = jdbc;
        }

        private void write(UUID organization) {
            jdbc.update("update organization set updated_at = updated_at + interval '1 second', version = version + 1 where id = ?", organization);
        }

        private void update(AuthenticatedUser user, UUID organization) {
            access.require(organization, user.id(), Permission.ORGANIZATION_UPDATE);
        }

        @PostMapping("/correct")
        void correct(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId) {
            update(user, organizationId);
            write(organizationId);
        }

        @PatchMapping("/correct-versioned")
        void correctVersioned(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId, @RequestBody Text body) {
            update(user, organizationId);
            VersionCheck.require(body.version(), jdbc.queryForObject("select version from organization where id = ?", Long.class, organizationId));
            write(organizationId);
        }

        @GetMapping("/correct-read")
        void correctRead(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId) {
            access.require(organizationId, user.id(), Permission.ORGANIZATION_READ);
        }

        @DeleteMapping("/correct-nested/{membershipId}")
        void correctNested(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId, @PathVariable UUID membershipId) {
            update(user, organizationId);
            if (jdbc.update("delete from organization_membership where id = ? and organization_id = ?", membershipId, organizationId) == 0) {
                throw ApiException.notFound("Membership not found").withMessage("NOT_FOUND.membership");
            }
        }

        @PostMapping("/no-check")
        void noCheck(@PathVariable UUID organizationId) {
            write(organizationId);
        }

        @PostMapping("/forbidden-for-outsiders")
        void forbiddenForOutsiders(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId) {
            try {
                update(user, organizationId);
            } catch (ApiException e) {
                throw ApiException.accessDenied();
            }
            write(organizationId);
        }

        @PostMapping("/no-permission-check")
        void noPermissionCheck(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId) {
            access.require(organizationId, user.id(), Permission.ORGANIZATION_READ);
            write(organizationId);
        }

        @PostMapping("/writes-then-refuses")
        void writesThenRefuses(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId) {
            write(organizationId);
            update(user, organizationId);
        }

        @PostMapping("/writes-elsewhere-then-refuses")
        void writesElsewhereThenRefuses(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId) {
            jdbc.update("update user_account set display_name = display_name || '.' where id = ?", user.id());
            update(user, organizationId);
            write(organizationId);
        }

        @PostMapping("/does-nothing")
        void doesNothing(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId) {
            update(user, organizationId);
        }

        @GetMapping("/read-that-writes")
        void readThatWrites(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId) {
            access.require(organizationId, user.id(), Permission.ORGANIZATION_READ);
            write(organizationId);
        }

        @DeleteMapping("/idor/{membershipId}")
        void idor(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId, @PathVariable UUID membershipId) {
            update(user, organizationId);
            if (jdbc.update("delete from organization_membership where id = ?", membershipId) == 0) {
                throw ApiException.notFound("Membership not found").withMessage("NOT_FOUND.membership");
            }
        }

        @DeleteMapping("/reveals-object/{membershipId}")
        void revealsObject(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId, @PathVariable UUID membershipId) {
            update(user, organizationId);
            if (jdbc.update("delete from organization_membership where id = ? and organization_id = ?", membershipId, organizationId) == 0) {
                Integer elsewhere = jdbc.queryForObject("select count(*) from organization_membership where id = ?", Integer.class, membershipId);
                throw ApiException.notFound("Not here").withMessage(elsewhere > 0 ? "NOT_FOUND.membership" : "NOT_FOUND.user");
            }
        }

        @GetMapping("/leaks-other-organizations")
        List<String> leaksOtherOrganizations(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId) {
            access.require(organizationId, user.id(), Permission.ORGANIZATION_READ);
            return jdbc.queryForList("select id::text from organization", String.class);
        }

        @PostMapping("/refusal-names-the-organization")
        void refusalNamesTheOrganization(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId, HttpServletResponse response) throws IOException {
            try {
                update(user, organizationId);
            } catch (ApiException e) {
                String name = jdbc.queryForObject("select name from organization where id = ?", String.class, organizationId);
                response.setStatus(e.getStatus().value());
                response.setContentType("application/json");
                response.getWriter().write("{\"code\":\"" + e.getCode() + "\",\"detail\":\"" + name + "\"}");
                return;
            }
            write(organizationId);
        }

        @GetMapping("/remembers-members")
        void remembersMembers(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId) {
            if (!remembered.contains(user.id() + "/" + organizationId)) {
                access.require(organizationId, user.id(), Permission.ORGANIZATION_READ);
                remembered.add(user.id() + "/" + organizationId);
            }
        }

        @PatchMapping("/ignores-named-version")
        void ignoresNamedVersion(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId, @RequestBody Map<String, Long> body) {
            update(user, organizationId);
            write(organizationId);
        }

        @DeleteMapping("/shared/{productId}/idor/{membershipId}")
        void sharedThenIdor(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId, @PathVariable UUID productId, @PathVariable UUID membershipId) {
            update(user, organizationId);
            if (jdbc.update("delete from organization_membership where id = ?", membershipId) == 0) {
                throw ApiException.notFound("Membership not found").withMessage("NOT_FOUND.membership");
            }
        }

        @PatchMapping("/accepts-a-higher-version")
        void acceptsAHigherVersion(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId, @RequestBody Text body) {
            update(user, organizationId);
            if (body.version() < jdbc.queryForObject("select version from organization where id = ?", Long.class, organizationId)) {
                throw ApiException.conflict("CONCURRENT_MODIFICATION", "Stale");
            }
            write(organizationId);
        }

        @PatchMapping("/correct-named-version")
        void correctNamedVersion(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId, @RequestBody Map<String, Long> body) {
            update(user, organizationId);
            VersionCheck.require(body.get("cartVersion"), jdbc.queryForObject("select version from organization where id = ?", Long.class, organizationId));
            write(organizationId);
        }

        @GetMapping("/products/{productId}")
        void product(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId, @PathVariable UUID productId) {
            access.require(organizationId, user.id(), Permission.ORGANIZATION_READ);
        }

        @PatchMapping("/ignores-version")
        void ignoresVersion(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId, @RequestBody Text body) {
            update(user, organizationId);
            write(organizationId);
        }

        @PatchMapping("/patch-without-version")
        void patchWithoutVersion(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId) {
            update(user, organizationId);
            write(organizationId);
        }

        @PostMapping("/correct-read-permission")
        void correctReadPermission(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId) {
            access.require(organizationId, user.id(), Permission.ORGANIZATION_READ);
            write(organizationId);
        }

        @PostMapping("/needs-body")
        void needsBody(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId, @Valid @RequestBody Text body) {
            update(user, organizationId);
            write(organizationId);
        }
    }
}
