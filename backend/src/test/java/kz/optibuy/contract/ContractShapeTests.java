package kz.optibuy.contract;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import kz.optibuy.IntegrationTestSupport;
import kz.optibuy.contract.ContractDivergences.Divergence;
import kz.optibuy.contract.ContractFixtures.Fixture;
import kz.optibuy.routes.RouteEntry;
import kz.optibuy.routes.RouteKey;
import kz.optibuy.routes.RouteRegistry;
import tools.jackson.databind.JsonNode;

/**
 * Compares the shape of the real responses of every implemented endpoint with the contract fixtures
 * (docs/api/fixtures; FUNCTIONAL_SPEC section 5). Known divergences are in {@link ContractDivergences}: each pins
 * the exact set of differences and the status, so a regression inside a divergent endpoint fails too.
 * <p>
 * Coverage: every route of the {@link RouteRegistry} has a scenario ({@link #routesAreCovered()}) or is listed in
 * {@link #EXEMPT_ROUTES} with the reason. A scenario names the route its request really hits, so an error scenario
 * of a framework check (413, 415) covers the route it hits, not an invented one.
 */
class ContractShapeTests extends IntegrationTestSupport {

    private static final int BODY_LIMIT = 1024 * 1024;

    private static final String ORG = "/api/organizations/{organizationId}";

    /** Routes of the registry without a scenario, with the reason. Empty: every route is compared. */
    static final Map<RouteKey, String> EXEMPT_ROUTES = Map.of();

    @FunctionalInterface
    interface Request {
        ResultActions perform(ContractShapeTests t) throws Exception;
    }

    /**
     * @param name the fixture ({@code identity/auth-me}) or, for a response the contract documents without a body,
     *        the name of its divergence entry
     * @param bodylessEndpoint the endpoint as the contract writes it (only without a fixture)
     * @param bodylessStatus 0 when the contract has a fixture; otherwise the status the contract documents for a
     *        response without a body (no fixture exists; the real response must have no body either)
     * @param route the route of the {@link RouteRegistry} that the request hits
     */
    record Scenario(String name, String bodylessEndpoint, int bodylessStatus, RouteKey route, Request request) {
        @Override
        public String toString() {
            return name;
        }

        Fixture documented() {
            return bodylessStatus == 0 ? ContractFixtures.load(name)
                    : new Fixture(name, bodylessEndpoint, bodylessStatus, "none", null);
        }
    }

    private static Scenario fixture(String name, HttpMethod method, String template, Request request) {
        return new Scenario(name, null, 0, new RouteKey(method, template), request);
    }

    private static Scenario bodyless(String name, String endpoint, int status, HttpMethod method, String template,
            Request request) {
        return new Scenario(name, endpoint, status, new RouteKey(method, template), request);
    }

    static Stream<Scenario> scenarios() {
        return Stream.of(
                fixture("identity/auth-csrf", HttpMethod.GET, "/api/auth/csrf", t -> t.newClient().get("/api/auth/csrf")),
                fixture("identity/auth-me", HttpMethod.GET, "/api/auth/me", t -> {
                    TestUser user = t.registerAndLogin("shape-me");
                    t.createOrganization(user, "Cafe", "CAFE"); // so the memberships[] elements are compared too
                    return user.client().get("/api/auth/me");
                }),
                fixture("identity/auth-login", HttpMethod.POST, "/api/auth/login", t -> {
                    TestUser user = t.registerAndLogin("shape-login");
                    t.createOrganization(user, "Cafe", "CAFE"); // so the memberships[] elements are compared too
                    return t.newClient().post("/api/auth/login", Map.of("email", user.email(), "password", PASSWORD));
                }),
                fixture("identity/auth-login-invalid-credentials", HttpMethod.POST, "/api/auth/login",
                        t -> t.newClient().post("/api/auth/login",
                                Map.of("email", uniqueEmail("nobody"), "password", PASSWORD))),
                // contract: `POST /api/auth/register` -> `202` without a body (01-identity.md); no fixture exists
                bodyless("identity/auth-register", "POST /api/auth/register", 202, HttpMethod.POST,
                        "/api/auth/register", t -> t.newClient().post("/api/auth/register",
                                Map.of("email", uniqueEmail("shape-register"), "password", PASSWORD,
                                        "displayName", "Shape Register"))),
                // contract: `POST /api/auth/logout` -> `204`
                bodyless("identity/auth-logout", "POST /api/auth/logout", 204, HttpMethod.POST, "/api/auth/logout",
                        t -> t.registerAndLogin("shape-logout").client().post("/api/auth/logout", null)),
                fixture("identity/auth-register-email-taken", HttpMethod.POST, "/api/auth/register", t -> {
                    String email = uniqueEmail("shape-taken");
                    Map<String, String> body = Map.of("email", email, "password", PASSWORD,
                            "displayName", "Shape Taken");
                    t.newClient().post("/api/auth/register", body);
                    return t.newClient().post("/api/auth/register", body);
                }),
                fixture("identity/organizations-list", HttpMethod.GET, "/api/organizations", t -> {
                    TestUser user = t.registerAndLogin("shape-orgs");
                    t.createOrganization(user, "Cafe One", "CAFE");
                    t.createOrganization(user, "Cafe Two", "CAFE");
                    return user.client().get("/api/organizations");
                }),
                fixture("identity/organization", HttpMethod.GET, ORG, t -> {
                    TestUser user = t.registerAndLogin("shape-org");
                    UUID org = t.createOrganization(user, "Cafe", "CAFE");
                    return user.client().get("/api/organizations/" + org);
                }),
                fixture("identity/organization-create", HttpMethod.POST, "/api/organizations",
                        t -> t.registerAndLogin("shape-create").client()
                                .post("/api/organizations", Map.of("name", "Cafe", "type", "CAFE"))),
                fixture("identity/organization-update", HttpMethod.PATCH, ORG, t -> {
                    TestUser user = t.registerAndLogin("shape-update");
                    UUID org = t.createOrganization(user, "Cafe", "CAFE");
                    return user.client().patch("/api/organizations/" + org, Map.of("name", "Renamed", "version", 0));
                }),
                fixture("identity/organization-not-found", HttpMethod.GET, ORG,
                        t -> t.registerAndLogin("shape-404").client().get("/api/organizations/" + UUID.randomUUID())),
                fixture("identity/organization-access-denied", HttpMethod.PATCH, ORG, t -> {
                    TestUser owner = t.registerAndLogin("shape-403-owner");
                    TestUser member = t.registerAndLogin("shape-403-member");
                    UUID org = t.createOrganization(owner, "Cafe", "CAFE");
                    owner.client().post("/api/organizations/" + org + "/members",
                            Map.of("email", member.email(), "role", "MEMBER"));
                    return member.client().patch("/api/organizations/" + org, Map.of("name", "Hacked", "version", 0));
                }),
                fixture("identity/members-list", HttpMethod.GET, ORG + "/members", t -> {
                    TestUser owner = t.registerAndLogin("shape-members-owner");
                    TestUser other = t.registerAndLogin("shape-members-other");
                    UUID org = t.createOrganization(owner, "Cafe", "CAFE");
                    owner.client().post("/api/organizations/" + org + "/members",
                            Map.of("email", other.email(), "role", "MEMBER"));
                    return owner.client().get("/api/organizations/" + org + "/members");
                }),
                fixture("identity/member-add", HttpMethod.POST, ORG + "/members", t -> {
                    TestUser owner = t.registerAndLogin("shape-add-owner");
                    TestUser other = t.registerAndLogin("shape-add-other");
                    UUID org = t.createOrganization(owner, "Cafe", "CAFE");
                    return owner.client().post("/api/organizations/" + org + "/members",
                            Map.of("email", other.email(), "role", "MEMBER"));
                }),
                // contract: `DELETE /api/organizations/{orgId}/members/{membershipId}` -> `204`
                bodyless("identity/member-delete", "DELETE /api/organizations/{orgId}/members/{membershipId}", 204,
                        HttpMethod.DELETE, ORG + "/members/{membershipId}", t -> {
                            TestUser owner = t.registerAndLogin("shape-del-owner");
                            TestUser other = t.registerAndLogin("shape-del-other");
                            UUID org = t.createOrganization(owner, "Cafe", "CAFE");
                            owner.client().post("/api/organizations/" + org + "/members",
                                    Map.of("email", other.email(), "role", "MEMBER"));
                            return owner.client().delete("/api/organizations/" + org + "/members/"
                                    + t.membershipIdOf(owner, org, other.id()));
                        }),
                fixture("identity/member-delete-last-owner", HttpMethod.DELETE, ORG + "/members/{membershipId}", t -> {
                    TestUser owner = t.registerAndLogin("shape-last-owner");
                    UUID org = t.createOrganization(owner, "Cafe", "CAFE");
                    return owner.client().delete("/api/organizations/" + org + "/members/"
                            + t.membershipIdOf(owner, org, owner.id()));
                }),
                fixture("identity/branches-list", HttpMethod.GET, ORG + "/branches", t -> {
                    TestUser owner = t.registerAndLogin("shape-br-list");
                    UUID org = t.createOrganization(owner, "Cafe", "CAFE");
                    UUID zone = t.insertDeliveryZone("Shape zone " + UUID.randomUUID(), null, false);
                    owner.client().post("/api/organizations/" + org + "/branches", Map.of("name", "Кафе на Абая",
                            "address", Map.of("city", "ALMATY", "street", "ул. Абая", "building", "10",
                                    "location", Map.of("lat", 43.2389, "lng", 76.9455)),
                            "deliveryZoneId", zone, "contactName", "Айгерим С."));
                    t.createBranch(owner, org, "Кафе в Самале");
                    return owner.client().get("/api/organizations/" + org + "/branches?archived=false");
                }),
                fixture("identity/branches-list-empty", HttpMethod.GET, ORG + "/branches", t -> {
                    TestUser owner = t.registerAndLogin("shape-br-empty");
                    UUID org = t.createOrganization(owner, "Cafe", "CAFE");
                    return owner.client().get("/api/organizations/" + org + "/branches");
                }),
                fixture("identity/branches-list-supplier-not-found", HttpMethod.GET, ORG + "/branches", t -> {
                    TestUser owner = t.registerAndLogin("shape-br-supplier");
                    UUID org = t.createOrganization(owner, "Supplier", "SUPPLIER");
                    return owner.client().get("/api/organizations/" + org + "/branches");
                }),
                fixture("identity/branch-create", HttpMethod.POST, ORG + "/branches", t -> {
                    TestUser owner = t.registerAndLogin("shape-br-create");
                    UUID org = t.createOrganization(owner, "Cafe", "CAFE");
                    t.createBranch(owner, org, "Первый");
                    return owner.client().post("/api/organizations/" + org + "/branches", Map.of("name", "Кафе в Самале",
                            "address", Map.of("city", "ALMATY", "street", "мкр. Самал-2", "building", "33",
                                    "unit", "пом. 4")));
                }),
                fixture("identity/branch-update", HttpMethod.PATCH, ORG + "/branches/{branchId}", t -> {
                    TestUser owner = t.registerAndLogin("shape-br-update");
                    UUID org = t.createOrganization(owner, "Cafe", "CAFE");
                    t.createBranch(owner, org, "Первый");
                    UUID branch = t.createBranch(owner, org, "Второй");
                    UUID zone = t.insertDeliveryZone("Shape zone " + UUID.randomUUID(), null, false);
                    return owner.client().patch("/api/organizations/" + org + "/branches/" + branch,
                            Map.of("deliveryZoneId", zone, "version", 0));
                }),
                fixture("identity/branch-update-default-false", HttpMethod.PATCH, ORG + "/branches/{branchId}", t -> {
                    TestUser owner = t.registerAndLogin("shape-br-default-false");
                    UUID org = t.createOrganization(owner, "Cafe", "CAFE");
                    UUID branch = t.createBranch(owner, org, "Первый");
                    return owner.client().patch("/api/organizations/" + org + "/branches/" + branch,
                            Map.of("isDefault", false, "version", 0));
                }),
                fixture("identity/branch-archive", HttpMethod.POST, ORG + "/branches/{branchId}/archive", t -> {
                    TestUser owner = t.registerAndLogin("shape-br-archive");
                    UUID org = t.createOrganization(owner, "Cafe", "CAFE");
                    t.createBranch(owner, org, "Первый");
                    UUID branch = t.createBranch(owner, org, "Второй");
                    return owner.client().post("/api/organizations/" + org + "/branches/" + branch + "/archive", null);
                }),
                fixture("identity/branch-archive-is-default", HttpMethod.POST, ORG + "/branches/{branchId}/archive", t -> {
                    TestUser owner = t.registerAndLogin("shape-br-archive-default");
                    UUID org = t.createOrganization(owner, "Cafe", "CAFE");
                    UUID first = t.createBranch(owner, org, "Первый");
                    t.createBranch(owner, org, "Второй");
                    return owner.client().post("/api/organizations/" + org + "/branches/" + first + "/archive", null);
                }),
                fixture("identity/branch-archive-last-active", HttpMethod.POST, ORG + "/branches/{branchId}/archive", t -> {
                    TestUser owner = t.registerAndLogin("shape-br-archive-last");
                    UUID org = t.createOrganization(owner, "Cafe", "CAFE");
                    UUID only = t.createBranch(owner, org, "Единственный");
                    return owner.client().post("/api/organizations/" + org + "/branches/" + only + "/archive", null);
                }),
                fixture("identity/branch-restore", HttpMethod.POST, ORG + "/branches/{branchId}/restore", t -> {
                    TestUser owner = t.registerAndLogin("shape-br-restore");
                    UUID org = t.createOrganization(owner, "Cafe", "CAFE");
                    t.createBranch(owner, org, "Первый");
                    UUID branch = t.createBranch(owner, org, "Второй");
                    owner.client().post("/api/organizations/" + org + "/branches/" + branch + "/archive", null);
                    return owner.client().post("/api/organizations/" + org + "/branches/" + branch + "/restore", null);
                }),
                // M-02 reference (document-types and required-documents stay "план": no tables, not implemented)
                fixture("reference/categories-list", HttpMethod.GET, "/api/reference/categories", t -> {
                    t.insertShapeCategories();
                    return t.registerAndLogin("shape-ref-cat").client().get("/api/reference/categories");
                }),
                fixture("reference/categories-list-kk", HttpMethod.GET, "/api/reference/categories", t -> {
                    t.insertShapeCategories();
                    return t.registerAndLogin("shape-ref-cat-kk").client().withHeader("Accept-Language", "kk")
                            .get("/api/reference/categories");
                }),
                fixture("reference/units-list", HttpMethod.GET, "/api/reference/units",
                        t -> t.registerAndLogin("shape-ref-units").client().get("/api/reference/units")),
                fixture("reference/delivery-zones-list", HttpMethod.GET, "/api/reference/delivery-zones", t -> {
                    t.insertDeliveryZone("Shape zone " + UUID.randomUUID(), null, "Описание", null, 10, false);
                    return t.registerAndLogin("shape-ref-zones").client().get("/api/reference/delivery-zones");
                }),
                fixture("common/unauthenticated", HttpMethod.GET, "/api/auth/me", t -> t.newClient().get("/api/auth/me")),
                fixture("common/validation-failed", HttpMethod.POST, "/api/organizations",
                        t -> t.registerAndLogin("shape-validation").client()
                                .post("/api/organizations", Map.of("name", "", "type", "CAFE"))),
                fixture("common/malformed-request", HttpMethod.PATCH, ORG, t -> {
                    TestUser user = t.registerAndLogin("shape-malformed");
                    UUID org = t.createOrganization(user, "Cafe", "CAFE");
                    return user.client().send(HttpMethod.PATCH, "/api/organizations/" + org, "{not json");
                }),
                fixture("common/not-found", HttpMethod.GET, ORG,
                        t -> t.registerAndLogin("shape-common-404").client()
                                .get("/api/organizations/" + UUID.randomUUID())),
                fixture("common/payload-too-large", HttpMethod.POST, "/api/organizations", t -> {
                    char[] padding = new char[BODY_LIMIT];
                    Arrays.fill(padding, 'a');
                    return t.newClient().postRaw("/api/organizations", "{\"name\":\"" + new String(padding) + "\"}");
                }),
                fixture("common/unsupported-media-type", HttpMethod.POST, "/api/auth/login",
                        t -> t.newClient().postWithContentType("/api/auth/login", MediaType.TEXT_PLAIN, "email=x")),
                fixture("common/invalid-sort", HttpMethod.GET, "/api/organizations",
                        t -> t.registerAndLogin("shape-sort").client().get("/api/organizations?sort=doesNotExist")),
                // logout is handled by the Spring Security filter chain, not a controller
                fixture("common/csrf-invalid", HttpMethod.POST, "/api/auth/logout",
                        t -> t.registerAndLogin("shape-csrf").client().postWithoutCsrf("/api/auth/logout", null)));
    }

    /** A root category and a child with one characteristic of each kind, so that every field is compared. */
    private void insertShapeCategories() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        UUID root = insertCategory(null, "shape-root-" + suffix, "Молочная продукция", "Сүт өнімдері", 20, "[]", false);
        insertCategory(root, "shape-milk-" + suffix, "Молоко", "Сүт", 10, """
                [{"key":"fat_percent","name":{"ru":"Жирность","kk":"Майлылығы"},"type":"NUMBER","unit":"%",
                  "options":null,"filterable":true,"matchRelevant":true},
                 {"key":"variety","name":{"ru":"Сорт","kk":"Сорт"},"type":"ENUM","unit":null,
                  "options":[{"value":"a","label":{"ru":"А","kk":"А"}}],"filterable":true,"matchRelevant":false}]
                """, false);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("scenarios")
    @DisplayName("the real response has the shape of the contract fixture")
    void realResponseMatchesTheFixtureShape(Scenario scenario) throws Exception {
        Fixture fixture = scenario.documented();

        ResultActions result = scenario.request().perform(this);
        int status = result.andReturn().getResponse().getStatus();
        String text = result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        Divergence known = ContractDivergences.KNOWN.get(fixture.name());
        boolean statusDiverges = known != null && known.status() != null;

        if (statusDiverges) {
            assertThat(known.status()).as("%s: the registered status equals the contract status: drop "
                    + "Divergence.status", fixture.name()).isNotEqualTo(fixture.status());
        }
        int expectedStatus = statusDiverges ? known.status() : fixture.status();
        assertThat(status).as("HTTP status of %s (%s): the contract says %s%s; body: %s", fixture.name(),
                fixture.endpoint(), fixture.status(),
                statusDiverges ? ", the registered divergence says " + known.status() : "", text)
                .isEqualTo(expectedStatus);
        if (fixture.problemCode() != null) {
            assertThat(json.readTree(text).path("code").asString()).as("problem code of %s", fixture.name())
                    .isEqualTo(fixture.problemCode());
        }

        Set<String> differences = differences(text, fixture);
        if (known == null) {
            assertThat(differences).as("%s (%s) diverges from the contract; fix the code, or register the divergence "
                    + "with its closing task in ContractDivergences", fixture.name(), fixture.endpoint()).isEmpty();
            return;
        }
        System.out.println("[contract] known divergence " + fixture.name() + " (" + known.task() + ", "
                + known.reason() + "): status " + status + ", " + differences);
        assertThat(statusDiverges || !known.differences().isEmpty())
                .as("%s is registered with neither a status nor differences: remove the entry", fixture.name())
                .isTrue();
        Set<String> unexpected = new TreeSet<>(differences);
        unexpected.removeAll(known.differences());
        assertThat(unexpected).as("%s (%s) has differences that are not pinned in ContractDivergences: a regression "
                + "in a known-divergent endpoint, or a new divergence (then add it with its task)", fixture.name(),
                fixture.endpoint()).isEmpty();
        Set<String> gone = new TreeSet<>(known.differences());
        gone.removeAll(differences);
        assertThat(gone).as("%s no longer has these pinned differences: the closing task (%s) made progress, "
                + "update the entry in ContractDivergences (remove it if nothing is left)", fixture.name(),
                known.task()).isEmpty();
    }

    /**
     * Differences of the real body from the documented one, with array indexes dropped (so the set does not depend
     * on how many elements a scenario creates). A response documented without a body must have none.
     */
    private Set<String> differences(String text, Fixture fixture) {
        if (fixture.body() == null) {
            return text.isBlank() ? Set.of() : Set.of("$: the contract has no body, got " + kindOf(text));
        }
        Set<String> found = new TreeSet<>();
        for (String difference : JsonShape.differences(json.readTree(text), fixture.body())) {
            found.add(difference.replaceAll("\\[\\d+]", "[]"));
        }
        return found;
    }

    private String kindOf(String text) {
        JsonNode node = json.readTree(text);
        return node.isObject() ? "an object" : node.isArray() ? "an array" : "a value";
    }

    @Test
    @DisplayName("every route of the RouteRegistry has a scenario or an explained exemption")
    void routesAreCovered() {
        Set<RouteKey> covered = new HashSet<>();
        scenarios().forEach(scenario -> covered.add(scenario.route()));
        Set<RouteKey> registered = new HashSet<>();
        RouteRegistry.ALL.stream().map(RouteEntry::key).forEach(registered::add);

        Set<String> missing = new TreeSet<>();
        for (RouteKey route : registered) {
            if (!covered.contains(route) && !EXEMPT_ROUTES.containsKey(route)) {
                missing.add(route.toString());
            }
        }
        assertThat(missing).as("routes without a contract scenario: add a Scenario (a fixture, or a bodyless one "
                + "for a response the contract documents without a body), or list the route in EXEMPT_ROUTES "
                + "with the reason").isEmpty();

        Set<String> unknown = new TreeSet<>();
        covered.stream().filter(route -> !registered.contains(route)).forEach(route -> unknown.add(route.toString()));
        EXEMPT_ROUTES.keySet().stream().filter(route -> !registered.contains(route))
                .forEach(route -> unknown.add(route.toString()));
        assertThat(unknown).as("a scenario or an exemption names a route that is not in the RouteRegistry").isEmpty();

        Set<String> both = new TreeSet<>();
        EXEMPT_ROUTES.keySet().stream().filter(covered::contains).forEach(route -> both.add(route.toString()));
        assertThat(both).as("exempt routes that have a scenario: drop the exemption").isEmpty();
        EXEMPT_ROUTES.forEach((route, reason) -> assertThat(reason).as("the reason for the exemption of %s", route)
                .isNotBlank());
    }
}
