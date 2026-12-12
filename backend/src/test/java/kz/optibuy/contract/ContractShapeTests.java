package kz.optibuy.contract;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import kz.optibuy.ApiClient;
import kz.optibuy.IntegrationTestSupport;
import kz.optibuy.contract.ContractDivergences.Divergence;
import kz.optibuy.contract.ContractFixtures.Fixture;
import kz.optibuy.routes.RouteEntry;
import kz.optibuy.routes.RouteKey;
import kz.optibuy.routes.RouteRegistry;
import kz.optibuy.routes.RouteWorld;
import kz.optibuy.sourcing.FakeSupplierSource;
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

    @Autowired
    private FakeSupplierSource fakeSource;

    private static final String ORG = "/api/organizations/{organizationId}";
    private static final String ORG_SUPPLIER = "/api/organizations/{supplierOrgId}/supplier";

    /** Routes of the registry without a scenario, with the reason. Empty: every route is compared. */
    /** D-42: the contract 12-platform-admin.md has no fixtures yet; PlatformAdminApiTests and the route registry check these routes. */
    private static final String D42 = "D-42: no fixture in docs/api/fixtures yet (12-platform-admin.md is described by types); PlatformAdminApiTests reads the answers";

    private static final String D42_CATALOG = "D-42 catalog: no fixture of docs/api/fixtures yet; AdminCatalogApiTests and the route registry check the behaviour";

    static final Map<RouteKey, String> EXEMPT_ROUTES = exempt();

    private static Map<RouteKey, String> exempt() {
        Map<RouteKey, String> routes = new java.util.HashMap<>();
        routes.put(new RouteKey(HttpMethod.GET, "/api/files/{fileId}/content"),
                "D-32: the answer is the bytes of a picture with its own Content-Type, not JSON; FilesApiTests reads its headers and bytes");
        routes.put(new RouteKey(HttpMethod.PATCH, "/api/auth/me"), D42);
        routes.put(new RouteKey(HttpMethod.GET, "/api/admin/applications"), D42);
        routes.put(new RouteKey(HttpMethod.GET, "/api/admin/applications/{applicationId}"), D42);
        routes.put(new RouteKey(HttpMethod.POST, "/api/admin/applications/{applicationId}/approve"), D42);
        routes.put(new RouteKey(HttpMethod.POST, "/api/admin/applications/{applicationId}/reject"), D42);
        routes.put(new RouteKey(HttpMethod.POST, "/api/admin/applications/{applicationId}/reopen"), D42);
        routes.put(new RouteKey(HttpMethod.GET, "/api/admin/accounts"), D42);
        routes.put(new RouteKey(HttpMethod.POST, "/api/admin/accounts"), D42);
        routes.put(new RouteKey(HttpMethod.GET, "/api/admin/accounts/{userId}"), D42);
        routes.put(new RouteKey(HttpMethod.PATCH, "/api/admin/accounts/{userId}"), D42);
        routes.put(new RouteKey(HttpMethod.POST, "/api/admin/accounts/{userId}/block"), D42);
        routes.put(new RouteKey(HttpMethod.POST, "/api/admin/accounts/{userId}/unblock"), D42);
        routes.put(new RouteKey(HttpMethod.POST, "/api/admin/accounts/{userId}/reset-password"), D42);
        routes.put(new RouteKey(HttpMethod.PATCH, "/api/admin/organizations/{id}"), D42);
        routes.put(new RouteKey(HttpMethod.GET, "/api/admin/settings"), D42);
        routes.put(new RouteKey(HttpMethod.PUT, "/api/admin/settings"), D42);
        routes.put(new RouteKey(HttpMethod.GET, "/api/admin/audit-log"), D42);
        routes.put(new RouteKey(HttpMethod.GET, "/api/admin/products/{id}"), D42_CATALOG);
        routes.put(new RouteKey(HttpMethod.POST, "/api/admin/products"), D42_CATALOG);
        routes.put(new RouteKey(HttpMethod.PATCH, "/api/admin/products/{id}"), D42_CATALOG);
        routes.put(new RouteKey(HttpMethod.POST, "/api/admin/products/{id}/image"), D42_CATALOG);
        routes.put(new RouteKey(HttpMethod.POST, "/api/admin/products/{id}/archive"), D42_CATALOG);
        routes.put(new RouteKey(HttpMethod.POST, "/api/admin/products/{id}/restore"), D42_CATALOG);
        routes.put(new RouteKey(HttpMethod.GET, "/api/admin/suppliers"), D42_CATALOG);
        routes.put(new RouteKey(HttpMethod.GET, "/api/admin/suppliers/{id}"), D42_CATALOG);
        routes.put(new RouteKey(HttpMethod.PATCH, "/api/admin/suppliers/{id}"), D42_CATALOG);
        routes.put(new RouteKey(HttpMethod.POST, "/api/admin/suppliers/{id}/publish"), D42_CATALOG);
        routes.put(new RouteKey(HttpMethod.POST, "/api/admin/suppliers/{id}/hide"), D42_CATALOG);
        routes.put(new RouteKey(HttpMethod.GET, "/api/admin/offers"), D42_CATALOG);
        routes.put(new RouteKey(HttpMethod.GET, "/api/admin/offers/{offerId}"), D42_CATALOG);
        routes.put(new RouteKey(HttpMethod.PATCH, "/api/admin/offers/{offerId}"), D42_CATALOG);
        routes.put(new RouteKey(HttpMethod.POST, "/api/admin/offers/{offerId}/archive"), D42_CATALOG);
        routes.put(new RouteKey(HttpMethod.POST, "/api/admin/offers/{offerId}/publish"), D42_CATALOG);
        return Map.copyOf(routes);
    }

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
                fixture("identity/auth-me-tour-update", HttpMethod.PUT, "/api/auth/me/tour",
                        t -> t.registerAndLogin("shape-tour").client().send(HttpMethod.PUT, "/api/auth/me/tour",
                                Map.of("active", true, "seen", List.of("catalog", "cart")))),
                fixture("identity/auth-me-tour-invalid", HttpMethod.PUT, "/api/auth/me/tour",
                        t -> t.registerAndLogin("shape-tour-bad").client().send(HttpMethod.PUT, "/api/auth/me/tour",
                                Map.of("active", true, "seen", List.of("Bad Key")))),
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
                // D-42: `POST /api/public/applications` -> `202` without a body (12-platform-admin.md)
                bodyless("identity/application-submit", "POST /api/public/applications", 202, HttpMethod.POST,
                        "/api/public/applications", t -> t.newClient().post("/api/public/applications",
                                Map.of("phone", "+77011234567", "email", uniqueEmail("shape-application"),
                                        "organizationName", "Shape Cafe", "clientType", "CAFE"))),
                // D-42: `POST /api/auth/me/password` -> `204`
                bodyless("identity/me-password", "POST /api/auth/me/password", 204, HttpMethod.POST, "/api/auth/me/password",
                        t -> t.registerAndLogin("shape-password").client().post("/api/auth/me/password",
                                Map.of("currentPassword", PASSWORD, "newPassword", "another correct horse battery"))),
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
                // D-33 the cart of a branch, its checkout, purchases, saved baskets, repeat. The cart is seeded with one supplier whose
                // delivery is free from a threshold and has a minimum order, so the shape of delivery and minimum order is the contract's.
                fixture("procurement/cart", HttpMethod.GET, ORG + "/cart", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    t.fillCart(seed);
                    return seed.owner().client().get(seed.cartUrl());
                }),
                fixture("procurement/cart-empty", HttpMethod.GET, ORG + "/cart", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    return seed.owner().client().get(seed.cartUrl());
                }),
                fixture("procurement/cart-line-put", HttpMethod.PUT, ORG + "/cart/lines/{offerId}", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    t.describeSupplier(seed, t.supplierOf(seed));
                    return seed.owner().client().send(HttpMethod.PUT, seed.lineUrl(t.offerOf(seed, false)), Map.of("quantity", "12"));
                }),
                fixture("procurement/cart-line-delete", HttpMethod.DELETE, ORG + "/cart/lines/{offerId}", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    t.fillCart(seed);
                    return seed.owner().client().delete(seed.lineUrl(t.offerOf(seed, false)));
                }),
                fixture("procurement/cart-clear", HttpMethod.DELETE, ORG + "/cart", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    t.fillCart(seed);
                    return seed.owner().client().delete(seed.cartUrl());
                }),
                // D-38 the "pickup" flag of the group of a supplier, D-39 the address of the delivery chosen at the checkout
                fixture("procurement/cart-pickup-put", HttpMethod.PUT, ORG + "/cart/suppliers/{supplierId}/pickup", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    UUID supplier = t.supplierOf(seed);
                    t.describeSupplier(seed, supplier);
                    t.jdbc.update("update delivery_terms set pickup_available = true where supplier_id = ?", supplier);
                    seed.owner().client().send(HttpMethod.PUT, seed.lineUrl(t.offerOf(seed, false)), Map.of("quantity", "12"));
                    return seed.owner().client().send(HttpMethod.PUT, seed.pickupUrl(supplier), Map.of("pickup", true));
                }),
                fixture("procurement/error-pickup-not-available", HttpMethod.PUT, ORG + "/cart/suppliers/{supplierId}/pickup", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    t.fillCart(seed);
                    return seed.owner().client().send(HttpMethod.PUT, seed.pickupUrl(t.supplierOf(seed)), Map.of("pickup", true));
                }),
                fixture("procurement/error-not-found-supplier-cart-pickup", HttpMethod.PUT, ORG + "/cart/suppliers/{supplierId}/pickup", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    t.fillCart(seed);
                    return seed.owner().client().send(HttpMethod.PUT, seed.pickupUrl(UUID.randomUUID()), Map.of("pickup", false));
                }),
                fixture("procurement/error-validation-delivery-address", HttpMethod.POST, ORG + "/cart/checkout", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    t.fillCart(seed);
                    return t.checkoutWithAddresses(seed, t.fingerprintOf(seed), null, List.of(Map.of("supplierId", t.supplierOf(seed),
                            "address", Map.of("city", "ALMATY", "street", "улица Фурманова", "building", " "))));
                }),
                fixture("procurement/error-validation-supplier-not-in-plan", HttpMethod.POST, ORG + "/cart/checkout", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    t.fillCart(seed);
                    return t.checkoutWithAddresses(seed, t.fingerprintOf(seed), null, List.of(Map.of("supplierId", UUID.randomUUID(),
                            "address", Map.of("city", "ALMATY", "street", "улица Фурманова", "building", "50"))));
                }),
                fixture("procurement/checkout-address-changed", HttpMethod.POST, ORG + "/cart/checkout", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    t.fillCart(seed);
                    return t.checkoutWithAddresses(seed, t.fingerprintOf(seed),
                            Map.of("city", "ALMATY", "street", "улица Фурманова", "building", "50"), null);
                }),
                fixture("procurement/error-branch-archived-cart", HttpMethod.PUT, ORG + "/cart/lines/{offerId}", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    UUID second = t.createBranch(seed.owner(), seed.org(), "Второй");
                    seed.owner().client().post("/api/organizations/" + seed.org() + "/branches/" + second + "/archive", null);
                    return seed.owner().client().send(HttpMethod.PUT, seed.lineUrl(t.offerOf(seed, false), second), Map.of("quantity", "1"));
                }),
                fixture("procurement/error-offer-unavailable", HttpMethod.PUT, ORG + "/cart/lines/{offerId}", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    UUID offer = t.offerOf(seed, false);
                    t.jdbc.update("update offer set availability = 'ABSENT' where id = ?", offer);
                    return seed.owner().client().send(HttpMethod.PUT, seed.lineUrl(offer), Map.of("quantity", "1"));
                }),
                fixture("procurement/error-validation-quantity", HttpMethod.PUT, ORG + "/cart/lines/{offerId}", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    return seed.owner().client().send(HttpMethod.PUT, seed.lineUrl(t.offerOf(seed, false)), Map.of("quantity", "1.5"));
                }),
                fixture("procurement/error-not-found-offer-cart", HttpMethod.PUT, ORG + "/cart/lines/{offerId}", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    return seed.owner().client().send(HttpMethod.PUT, seed.lineUrl(UUID.randomUUID()), Map.of("quantity", "1"));
                }),
                fixture("procurement/checkout-preview", HttpMethod.POST, ORG + "/cart/checkout-preview", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    t.fillCart(seed);
                    return seed.owner().client().post(seed.previewUrl(), null);
                }),
                fixture("procurement/error-cart-empty", HttpMethod.POST, ORG + "/cart/checkout-preview", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    return seed.owner().client().post(seed.previewUrl(), null);
                }),
                fixture("procurement/checkout", HttpMethod.POST, ORG + "/cart/checkout", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    t.fillCart(seed);
                    return t.checkoutRequest(seed, "AS_IS", t.fingerprintOf(seed), "2099-01-01");
                }),
                fixture("procurement/error-cart-has-unavailable-lines", HttpMethod.POST, ORG + "/cart/checkout", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    t.fillCart(seed);
                    String fingerprint = t.fingerprintOf(seed);
                    t.jdbc.update("update offer set availability = 'ABSENT' where id = ?", t.offerOf(seed, false));
                    return t.checkoutRequest(seed, "AS_IS", fingerprint, "2099-01-01");
                }),
                fixture("procurement/error-plan-not-available", HttpMethod.POST, ORG + "/cart/checkout", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    t.fillCart(seed);
                    return t.checkoutRequest(seed, "FEWER_DELIVERIES", t.fingerprintOf(seed), "2099-01-01");
                }),
                fixture("procurement/error-offers-changed", HttpMethod.POST, ORG + "/cart/checkout", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    t.fillCart(seed);
                    String fingerprint = t.fingerprintOf(seed);
                    t.jdbc.update("update offer set price_amount = price_amount + 100 where product_id = ? and price_amount is not null",
                            seed.product());
                    return t.checkoutRequest(seed, "AS_IS", fingerprint, "2099-01-01");
                }),
                fixture("procurement/error-validation-delivery-date", HttpMethod.POST, ORG + "/cart/checkout", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    t.fillCart(seed);
                    return t.checkoutRequest(seed, "AS_IS", t.fingerprintOf(seed), "2020-01-01");
                }),
                fixture("procurement/purchases-list", HttpMethod.GET, ORG + "/purchases", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    t.purchaseOf(seed);
                    return seed.owner().client().get(seed.purchasesUrl() + "?page=0&size=20&sort=createdAt,desc");
                }),
                fixture("procurement/purchases-list-saved", HttpMethod.GET, ORG + "/purchases", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    UUID[] ids = t.purchaseOf(seed);
                    seed.owner().client().send(HttpMethod.PUT, seed.purchasesUrl() + "/" + ids[0] + "/saved", Map.of("title", "Закупка на неделю"));
                    return seed.owner().client().get(seed.purchasesUrl() + "?saved=true&page=0&size=20&sort=savedAt,desc");
                }),
                fixture("procurement/purchase-awaiting-confirmation", HttpMethod.GET, ORG + "/purchases/{purchaseId}", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    UUID[] ids = t.purchaseOf(seed);
                    t.mark(seed, ids, Map.of("type", "SENT"));
                    return seed.owner().client().get(seed.purchasesUrl() + "/" + ids[0]);
                }),
                fixture("procurement/error-not-found-foreign-purchase", HttpMethod.GET, ORG + "/purchases/{purchaseId}", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    return seed.owner().client().get(seed.purchasesUrl() + "/" + UUID.randomUUID());
                }),
                fixture("procurement/purchase-saved", HttpMethod.PUT, ORG + "/purchases/{purchaseId}/saved", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    UUID[] ids = t.purchaseOf(seed);
                    return seed.owner().client().send(HttpMethod.PUT, seed.purchasesUrl() + "/" + ids[0] + "/saved", Map.of("title", "Закупка на неделю"));
                }),
                fixture("procurement/purchase-unsaved", HttpMethod.DELETE, ORG + "/purchases/{purchaseId}/saved", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    UUID[] ids = t.purchaseOf(seed);
                    seed.owner().client().send(HttpMethod.PUT, seed.purchasesUrl() + "/" + ids[0] + "/saved", Map.of("title", "Закупка на неделю"));
                    return seed.owner().client().delete(seed.purchasesUrl() + "/" + ids[0] + "/saved");
                }),
                fixture("procurement/repeat", HttpMethod.POST, ORG + "/purchases/{purchaseId}/repeat", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    UUID[] ids = t.purchaseOf(seed);
                    return seed.owner().client().post(seed.purchasesUrl() + "/" + ids[0] + "/repeat", Map.of());
                }),
                fixture("procurement/request-text-edit", HttpMethod.PUT, ORG + "/purchases/{purchaseId}/sub-orders/{subOrderId}/request-text", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    UUID[] ids = t.purchaseOf(seed);
                    return seed.owner().client().send(HttpMethod.PUT, seed.subOrderUrl(ids) + "/request-text",
                            Map.of("text", "Здравствуйте! Нужна доставка до обеда.", "version", t.subOrderVersion(seed, ids)));
                }),
                fixture("procurement/request-text-reset", HttpMethod.POST, ORG + "/purchases/{purchaseId}/sub-orders/{subOrderId}/request-text/reset", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    UUID[] ids = t.purchaseOf(seed);
                    return seed.owner().client().post(seed.subOrderUrl(ids) + "/request-text/reset", null);
                }),
                fixture("procurement/mark-sent", HttpMethod.POST, ORG + "/purchases/{purchaseId}/sub-orders/{subOrderId}/marks", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    UUID[] ids = t.purchaseOf(seed);
                    return t.markRequest(seed, ids, Map.of("type", "SENT"));
                }),
                fixture("procurement/error-invalid-transition", HttpMethod.POST, ORG + "/purchases/{purchaseId}/sub-orders/{subOrderId}/marks", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    UUID[] ids = t.purchaseOf(seed);
                    return t.markRequest(seed, ids, Map.of("type", "CONFIRMED"));
                }),
                fixture("procurement/error-validation-mark-changed-without-terms", HttpMethod.POST, ORG + "/purchases/{purchaseId}/sub-orders/{subOrderId}/marks", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    UUID[] ids = t.purchaseOf(seed);
                    t.mark(seed, ids, Map.of("type", "SENT"));
                    return t.markRequest(seed, ids, Map.of("type", "CHANGED"));
                }),
                // M-02 catalog: the product list and the card; the error fixtures are of the offers endpoint but of the same shape
                fixture("catalog/products-page", HttpMethod.GET, ORG + "/catalog/products", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    return seed.owner().client().get(seed.productsUrl() + "?categoryId=" + seed.category() + "&branchId=" + seed.branch());
                }),
                fixture("catalog/products-page-no-branch", HttpMethod.GET, ORG + "/catalog/products", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    return seed.owner().client().get(seed.productsUrl() + "?categoryId=" + seed.category());
                }),
                fixture("catalog/products-page-empty", HttpMethod.GET, ORG + "/catalog/products", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    return seed.owner().client().get(seed.productsUrl() + "?q=zq" + UUID.randomUUID().toString().replace("-", ""));
                }),
                fixture("catalog/product-detail", HttpMethod.GET, ORG + "/catalog/products/{productId}", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    return seed.owner().client().get(seed.productsUrl() + "/" + seed.product() + "?branchId=" + seed.branch());
                }),
                fixture("catalog/error-not-found-product", HttpMethod.GET, ORG + "/catalog/products/{productId}", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    return seed.owner().client().get(seed.productsUrl() + "/" + UUID.randomUUID());
                }),
                fixture("catalog/error-not-found-branch", HttpMethod.GET, ORG + "/catalog/products", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    return seed.owner().client().get(seed.productsUrl() + "?branchId=" + UUID.randomUUID());
                }),
                fixture("catalog/error-invalid-sort", HttpMethod.GET, ORG + "/catalog/products", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    return seed.owner().client().get(seed.productsUrl() + "?sort=price");
                }),
                // D-35 similar products and the marks of suppliers
                fixture("catalog/products-similar", HttpMethod.GET, ORG + "/catalog/products/{productId}/similar", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    t.addSimilarProduct(seed);
                    return seed.owner().client().get(seed.productsUrl() + "/" + seed.product() + "/similar?branchId=" + seed.branch());
                }),
                fixture("catalog/products-similar-empty", HttpMethod.GET, ORG + "/catalog/products/{productId}/similar", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    return seed.owner().client().get(seed.productsUrl() + "/" + seed.product() + "/similar");
                }),
                fixture("relationships/supplier-marks-get", HttpMethod.GET, ORG + "/supplier-marks", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    seed.owner().client().send(HttpMethod.PUT, seed.marksUrl() + "/" + t.supplierOf(seed), Map.of("mark", "MINE"));
                    return seed.owner().client().get(seed.marksUrl());
                }),
                fixture("relationships/supplier-marks-put", HttpMethod.PUT, ORG + "/supplier-marks/{supplierId}", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    return seed.owner().client().send(HttpMethod.PUT, seed.marksUrl() + "/" + t.supplierOf(seed), Map.of("mark", "MINE"));
                }),
                fixture("relationships/supplier-marks-delete", HttpMethod.DELETE, ORG + "/supplier-marks/{supplierId}", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    return seed.owner().client().delete(seed.marksUrl() + "/" + t.supplierOf(seed));
                }),
                // D-36 search for a supplier outside the platform (the source is the fake of SourcingTestConfiguration)
                fixture("sourcing/sourcing-request-create", HttpMethod.POST, ORG + "/sourcing-requests", t -> {
                    TestUser owner = t.registerAndLogin("shape-src-create");
                    UUID org = t.createOrganization(owner, "Cafe", "CAFE");
                    return owner.client().post("/api/organizations/" + org + "/sourcing-requests",
                            Map.of("query", "сливки 33 % 1 л", "quantity", "10 л", "note", "Нужна доставка утром"));
                }),
                fixture("sourcing/sourcing-request-get", HttpMethod.GET, ORG + "/sourcing-requests/{requestId}", t -> {
                    TestUser owner = t.registerAndLogin("shape-src-get");
                    UUID org = t.createOrganization(owner, "Cafe", "CAFE");
                    String[] ids = t.makeSourcingRequest(owner, org);
                    owner.client().post("/api/organizations/" + org + "/sourcing-requests/" + ids[0] + "/candidates/" + ids[1] + "/contacts",
                            Map.of("channel", "WHATSAPP"));
                    return owner.client().get("/api/organizations/" + org + "/sourcing-requests/" + ids[0]);
                }),
                fixture("sourcing/sourcing-candidate-contacts", HttpMethod.POST, ORG + "/sourcing-requests/{requestId}/candidates/{candidateId}/contacts", t -> {
                    TestUser owner = t.registerAndLogin("shape-src-contacts");
                    UUID org = t.createOrganization(owner, "Cafe", "CAFE");
                    String[] ids = t.makeSourcingRequest(owner, org);
                    return owner.client().post("/api/organizations/" + org + "/sourcing-requests/" + ids[0] + "/candidates/" + ids[1] + "/contacts",
                            Map.of("channel", "WHATSAPP"));
                }),
                fixture("sourcing/sourcing-request-create-invalid", HttpMethod.POST, ORG + "/sourcing-requests", t -> {
                    TestUser owner = t.registerAndLogin("shape-src-invalid");
                    UUID org = t.createOrganization(owner, "Cafe", "CAFE");
                    return owner.client().post("/api/organizations/" + org + "/sourcing-requests", Map.of("query", "а"));
                }),
                fixture("sourcing/sourcing-request-create-unavailable", HttpMethod.POST, ORG + "/sourcing-requests", t -> {
                    TestUser owner = t.registerAndLogin("shape-src-off");
                    UUID org = t.createOrganization(owner, "Cafe", "CAFE");
                    t.fakeSource.enable(false);
                    try {
                        return owner.client().post("/api/organizations/" + org + "/sourcing-requests", Map.of("query", "сливки"));
                    } finally {
                        t.fakeSource.reset();
                    }
                }),
                fixture("sourcing/sourcing-request-create-rate-limited", HttpMethod.POST, ORG + "/sourcing-requests", t -> {
                    TestUser owner = t.registerAndLogin("shape-src-limit");
                    UUID org = t.createOrganization(owner, "Cafe", "CAFE");
                    for (int i = 0; i < 20; i++) {
                        owner.client().post("/api/organizations/" + org + "/sourcing-requests", Map.of("query", "сливки"));
                    }
                    return owner.client().post("/api/organizations/" + org + "/sourcing-requests", Map.of("query", "сливки"));
                }),
                fixture("sourcing/sourcing-request-get-not-found", HttpMethod.GET, ORG + "/sourcing-requests/{requestId}", t -> {
                    TestUser owner = t.registerAndLogin("shape-src-404");
                    UUID org = t.createOrganization(owner, "Cafe", "CAFE");
                    return owner.client().get("/api/organizations/" + org + "/sourcing-requests/" + UUID.randomUUID());
                }),
                fixture("sourcing/sourcing-candidate-contacts-invalid", HttpMethod.POST, ORG + "/sourcing-requests/{requestId}/candidates/{candidateId}/contacts", t -> {
                    TestUser owner = t.registerAndLogin("shape-src-call");
                    UUID org = t.createOrganization(owner, "Cafe", "CAFE");
                    String[] ids = t.makeSourcingRequest(owner, org);
                    return owner.client().post("/api/organizations/" + org + "/sourcing-requests/" + ids[0] + "/candidates/" + ids[1] + "/contacts",
                            Map.of("channel", "PHONE"));
                }),
                // D-40 statistics of a supplier, the year of a cafe, pseudonymous analytics
                fixture("analytics/supplier-analytics", HttpMethod.GET, ORG_SUPPLIER + "/analytics", t -> t.supplierAnalytics("shape-an-sup", "")),
                fixture("analytics/supplier-analytics-empty", HttpMethod.GET, ORG_SUPPLIER + "/analytics",
                        t -> t.supplierAnalytics("shape-an-sup-empty", "?from=" + java.time.LocalDate.now().minusDays(6) + "&to=" + java.time.LocalDate.now())),
                fixture("analytics/error-validation-failed-period", HttpMethod.GET, ORG_SUPPLIER + "/analytics",
                        t -> t.supplierAnalytics("shape-an-sup-bad", "?from=2026-11-22&to=2026-11-16")),
                fixture("analytics/insights", HttpMethod.GET, "/api/organizations/{cafeOrgId}/insights", t -> {
                    TestUser owner = t.registerAndLogin("shape-an-insights");
                    UUID org = t.createOrganization(owner, "Cafe", "CAFE");
                    return owner.client().get("/api/organizations/" + org + "/insights");
                }),
                fixture("analytics/insights-empty", HttpMethod.GET, "/api/organizations/{cafeOrgId}/insights", t -> {
                    TestUser owner = t.registerAndLogin("shape-an-insights-empty");
                    UUID org = t.createOrganization(owner, "Cafe", "CAFE");
                    return owner.client().get("/api/organizations/" + org + "/insights?year=2025");
                }),
                bodyless("analytics/insights-activity", "POST …/insights/activity", 204, HttpMethod.POST, "/api/organizations/{cafeOrgId}/insights/activity", t -> {
                    TestUser owner = t.registerAndLogin("shape-an-activity");
                    UUID org = t.createOrganization(owner, "Cafe", "CAFE");
                    return owner.client().post("/api/organizations/" + org + "/insights/activity", Map.of("seconds", Map.of("CATALOG", 60)));
                }),
                fixture("analytics/error-validation-failed-activity", HttpMethod.POST, "/api/organizations/{cafeOrgId}/insights/activity", t -> {
                    TestUser owner = t.registerAndLogin("shape-an-activity-bad");
                    UUID org = t.createOrganization(owner, "Cafe", "CAFE");
                    return owner.client().post("/api/organizations/" + org + "/insights/activity", Map.of("seconds", Map.of("CATALOG", 3601)));
                }),
                fixture("analytics/analytics-batch", HttpMethod.POST, "/api/analytics/batch", t -> t.registerAndLogin("shape-an-batch").client()
                        .post("/api/analytics/batch", Map.of("events", List.of(
                                Map.of("name", "PAGE_VIEW", "at", "2026-11-22T10:15:30Z", "page", "/catalog/[product-id]", "role", "CAFE", "durationMs", 4200),
                                Map.of("name", "LOGIN", "at", "2026-11-22T10:15:30Z", "page", "/catalog", "role", "CAFE"))))),
                fixture("analytics/error-validation-failed-batch", HttpMethod.POST, "/api/analytics/batch",
                        t -> t.registerAndLogin("shape-an-batch-bad").client().post("/api/analytics/batch", Map.of("events", List.of()))),
                fixture("analytics/error-rate-limited-batch", HttpMethod.POST, "/api/analytics/batch", t -> {
                    TestUser user = t.registerAndLogin("shape-an-batch-limit");
                    Map<String, Object> body = Map.of("events", List.of(Map.of("name", "PAGE_VIEW", "at", "2026-11-22T10:15:30Z", "page", "/catalog", "role", "CAFE")));
                    for (int i = 0; i < 30; i++) {
                        user.client().post("/api/analytics/batch", body);
                    }
                    return user.client().post("/api/analytics/batch", body);
                }),
                bodyless("analytics/rating", "POST /api/analytics/rating", 204, HttpMethod.POST, "/api/analytics/rating",
                        t -> t.registerAndLogin("shape-an-rating").client().post("/api/analytics/rating", Map.of("rating", "GOOD", "context", "CHECKOUT"))),
                // M-03 café catalog: offers and suppliers
                fixture("catalog/product-offers-page", HttpMethod.GET, ORG + "/catalog/products/{productId}/offers", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    return seed.owner().client().get(seed.productsUrl() + "/" + seed.product() + "/offers?branchId=" + seed.branch());
                }),
                fixture("catalog/product-offers-empty", HttpMethod.GET, ORG + "/catalog/products/{productId}/offers", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    return seed.owner().client().get(seed.productsUrl() + "/" + seed.product() + "/offers?onlyMySuppliers=true");
                }),
                fixture("catalog/error-not-found-product-offers", HttpMethod.GET, ORG + "/catalog/products/{productId}/offers", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    return seed.owner().client().get(seed.productsUrl() + "/" + UUID.randomUUID() + "/offers");
                }),
                fixture("catalog/offer-detail", HttpMethod.GET, ORG + "/catalog/offers/{offerId}", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    return seed.owner().client().get(seed.catalogUrl() + "/offers/" + t.offerOf(seed, false) + "?branchId=" + seed.branch());
                }),
                fixture("catalog/offer-detail-unknown-price", HttpMethod.GET, ORG + "/catalog/offers/{offerId}", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    return seed.owner().client().get(seed.catalogUrl() + "/offers/" + t.offerOf(seed, true));
                }),
                fixture("catalog/error-not-found-offer", HttpMethod.GET, ORG + "/catalog/offers/{offerId}", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    return seed.owner().client().get(seed.catalogUrl() + "/offers/" + UUID.randomUUID());
                }),
                fixture("catalog/suppliers-page", HttpMethod.GET, ORG + "/catalog/suppliers", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    return seed.owner().client().get(seed.catalogUrl() + "/suppliers?branchId=" + seed.branch());
                }),
                fixture("catalog/suppliers-page-empty", HttpMethod.GET, ORG + "/catalog/suppliers", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    return seed.owner().client().get(seed.catalogUrl() + "/suppliers?q=zq" + UUID.randomUUID().toString().replace("-", ""));
                }),
                fixture("catalog/supplier-profile", HttpMethod.GET, ORG + "/catalog/suppliers/{supplierId}", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    UUID supplier = t.supplierOf(seed);
                    t.describeSupplier(seed, supplier);
                    return seed.owner().client().get(seed.catalogUrl() + "/suppliers/" + supplier + "?branchId=" + seed.branch());
                }),
                fixture("catalog/supplier-profile-unknown-terms", HttpMethod.GET, ORG + "/catalog/suppliers/{supplierId}", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    UUID bare = UUID.randomUUID();
                    t.jdbc.update("insert into supplier (id, name, published_at, source_kind, created_at, updated_at, version) "
                            + "values (?, 'ИП Сочные грядки', now(), 'OPERATOR', now(), now(), 0)", bare);
                    return seed.owner().client().get(seed.catalogUrl() + "/suppliers/" + bare + "?branchId=" + seed.branch());
                }),
                fixture("catalog/error-not-found-supplier", HttpMethod.GET, ORG + "/catalog/suppliers/{supplierId}", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    return seed.owner().client().get(seed.catalogUrl() + "/suppliers/" + UUID.randomUUID());
                }),
                fixture("catalog/supplier-offers-page", HttpMethod.GET, ORG + "/catalog/suppliers/{supplierId}/offers", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    return seed.owner().client().get(seed.catalogUrl() + "/suppliers/" + t.supplierOf(seed) + "/offers?branchId=" + seed.branch());
                }),
                fixture("catalog/supplier-offers-empty", HttpMethod.GET, ORG + "/catalog/suppliers/{supplierId}/offers", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    return seed.owner().client().get(seed.catalogUrl() + "/suppliers/" + t.supplierOf(seed) + "/offers?q=zq"
                            + UUID.randomUUID().toString().replace("-", ""));
                }),
                fixture("catalog/supplier-documents-empty", HttpMethod.GET, ORG + "/catalog/suppliers/{supplierId}/documents", t -> {
                    CatalogSeed seed = t.seedCatalog();
                    return seed.owner().client().get(seed.catalogUrl() + "/suppliers/" + t.supplierOf(seed) + "/documents");
                }),
                // M-03 supplier: the profile and the delivery terms of the cabinet
                fixture("supplier/profile-unpublished", HttpMethod.GET, SUPPLIER_PROFILE, t -> {
                    SupplierSeed seed = t.seedSupplier();
                    return seed.owner().client().get(seed.url("profile"));
                }),
                fixture("supplier/profile-patch", HttpMethod.PATCH, SUPPLIER_PROFILE, t -> {
                    SupplierSeed seed = t.seedSupplier();
                    return seed.owner().client().patch(seed.url("profile"), Map.of(
                            "description", Map.of("ru", "Овощи, фрукты, молочная продукция. Доставка по Алматы.",
                                    "kk", "Көкөністер, жемістер, сүт өнімдері. Алматы бойынша жеткізу."),
                            "categoryIds", java.util.List.of(
                                    t.insertCategory(null, "cat-" + UUID.randomUUID(), "Овощи " + UUID.randomUUID(), null, 0, "[]", false),
                                    t.insertCategory(null, "cat-" + UUID.randomUUID(), "Фрукты " + UUID.randomUUID(), null, 0, "[]", false)),
                            "contacts", java.util.List.of(
                                    Map.of("kind", "PHONE", "value", "+77010000001", "label", "Отдел продаж", "preferred", true),
                                    Map.of("kind", "WHATSAPP", "value", "+77010000002", "preferred", false)),
                            "version", 0));
                }),
                // D-37: the address of the supplier; the point is not sent, the geocoder of the tests finds nothing
                fixture("supplier/profile-patch-address", HttpMethod.PATCH, SUPPLIER_PROFILE, t -> {
                    SupplierSeed seed = t.seedSupplier();
                    return seed.owner().client().patch(seed.url("profile"), Map.of(
                            "address", Map.of("city", "ALMATY", "street", "ул. Абая", "building", "10", "unit", "5",
                                    "comment", "Вход со двора, склад слева"),
                            "version", 0));
                }),
                fixture("supplier/profile-patch-address-invalid", HttpMethod.PATCH, SUPPLIER_PROFILE, t -> {
                    SupplierSeed seed = t.seedSupplier();
                    return seed.owner().client().patch(seed.url("profile"), Map.of(
                            "address", Map.of("city", "ALMATY", "street", "ул. Абая", "building", "10",
                                    "location", Map.of("lat", 51.1694, "lng", 71.4491)),
                            "version", 0));
                }),
                fixture("supplier/profile-patch-conflict", HttpMethod.PATCH, SUPPLIER_PROFILE, t -> {
                    SupplierSeed seed = t.seedSupplier();
                    return seed.owner().client().patch(seed.url("profile"), Map.of("description", Map.of("ru", "Старое"), "version", 5));
                }),
                fixture("supplier/profile-patch-denied", HttpMethod.PATCH, SUPPLIER_PROFILE, t -> {
                    SupplierSeed seed = t.seedSupplier();
                    TestUser analyst = t.registerAndLogin("shape-sup-analyst");
                    seed.owner().client().post("/api/organizations/" + seed.org() + "/members",
                            Map.of("email", analyst.email(), "role", "MEMBER"));
                    return analyst.client().patch(seed.url("profile"), Map.of("description", Map.of("ru", "Правка"), "version", 0));
                }),
                fixture("supplier/delivery-terms-get-unfilled", HttpMethod.GET, SUPPLIER_DELIVERY_TERMS, t -> {
                    SupplierSeed seed = t.seedSupplier();
                    return seed.owner().client().get(seed.url("delivery-terms"));
                }),
                fixture("supplier/delivery-terms-get", HttpMethod.GET, SUPPLIER_DELIVERY_TERMS, t -> {
                    SupplierSeed seed = t.seedSupplier();
                    seed.owner().client().send(HttpMethod.PUT, seed.url("delivery-terms"), Map.of(
                            // the comparison takes the first element of the fixture's list for every element of the real one,
                            // and the cost rule is a union: so every zone here is a FREE_FROM, the first kind of the fixture
                            "zones", java.util.List.of(
                                    zoneTerms(seed.zones().get(0), Map.of("kind", "FREE_FROM", "threshold", money("50000.00"),
                                            "otherwise", money("2000.00")), 1, java.util.List.of("MON", "WED", "FRI"), "14:00"),
                                    zoneTerms(seed.zones().get(1), Map.of("kind", "FREE_FROM", "threshold", money("80000.00"),
                                            "otherwise", money("3000.00")), 2, java.util.List.of("TUE", "FRI"), "10:00")),
                            "minimumOrder", Map.of("kind", "AMOUNT", "amount", money("30000.00"), "includesDelivery", "NO"),
                            "notes", Map.of("ru", "Доставка в день заказа при заказе до 14:00"),
                            "version", 0));
                    return seed.owner().client().get(seed.url("delivery-terms"));
                }),
                fixture("supplier/delivery-terms-put", HttpMethod.PUT, SUPPLIER_DELIVERY_TERMS, t -> {
                    SupplierSeed seed = t.seedSupplier();
                    return seed.owner().client().send(HttpMethod.PUT, seed.url("delivery-terms"), Map.of(
                            "zones", java.util.List.of(
                                    zoneTerms(seed.zones().get(0), Map.of("kind", "FREE_FROM", "threshold", money("50000.00"),
                                            "otherwise", money("2000.00")), 1, java.util.List.of("MON", "WED", "FRI"), "14:00"),
                                    zoneTerms(seed.zones().get(1), Map.of("kind", "FREE_FROM", "threshold", money("80000.00"),
                                            "otherwise", money("3000.00")), 2, java.util.List.of("TUE"), "10:00")),
                            "minimumOrder", Map.of("kind", "NONE"),
                            "version", 0));
                }),
                fixture("supplier/delivery-terms-put-conflict", HttpMethod.PUT, SUPPLIER_DELIVERY_TERMS, t -> {
                    SupplierSeed seed = t.seedSupplier();
                    return seed.owner().client().send(HttpMethod.PUT, seed.url("delivery-terms"),
                            Map.of("zones", java.util.List.of(), "minimumOrder", Map.of("kind", "NONE"), "version", 7));
                }),
                fixture("supplier/delivery-terms-put-invalid", HttpMethod.PUT, SUPPLIER_DELIVERY_TERMS, t -> {
                    SupplierSeed seed = t.seedSupplier();
                    return seed.owner().client().send(HttpMethod.PUT, seed.url("delivery-terms"), Map.of(
                            "zones", java.util.List.of(zoneTerms(seed.zones().get(0), Map.of("kind", "UNKNOWN"), null, null, "25:00")),
                            "minimumOrder", Map.of("kind", "NONE"), "version", 0));
                }),
                fixture("supplier/delivery-terms-put-denied", HttpMethod.PUT, SUPPLIER_DELIVERY_TERMS, t -> {
                    SupplierSeed seed = t.seedSupplier();
                    TestUser analyst = t.registerAndLogin("shape-sup-analyst-put");
                    seed.owner().client().post("/api/organizations/" + seed.org() + "/members",
                            Map.of("email", analyst.email(), "role", "MEMBER"));
                    return analyst.client().send(HttpMethod.PUT, seed.url("delivery-terms"),
                            Map.of("zones", java.util.List.of(), "minimumOrder", Map.of("kind", "NONE"), "version", 0));
                }),
                // M-03 supplier offers
                fixture("supplier/offer-create", HttpMethod.POST, SUPPLIER_OFFERS, t -> {
                    SupplierSeed seed = t.seedSupplier();
                    return seed.owner().client().post(seed.url("offers"), t.offerBody(t.insertOfferCategory(), "Помидоры", false));
                }),
                fixture("supplier/offer-create-invalid", HttpMethod.POST, SUPPLIER_OFFERS, t -> {
                    SupplierSeed seed = t.seedSupplier();
                    Map<String, Object> body = new java.util.LinkedHashMap<>(t.offerBody(null, "", false));
                    body.put("pack", Map.of("kind", "CRATE", "innerCount", 0, "content", Map.of("value", "6", "unit", "KG")));
                    return seed.owner().client().post(seed.url("offers"), body);
                }),
                fixture("supplier/offer-create-malformed", HttpMethod.POST, SUPPLIER_OFFERS, t -> {
                    SupplierSeed seed = t.seedSupplier();
                    Map<String, Object> body = new java.util.LinkedHashMap<>(t.offerBody(null, "Помидоры", false));
                    body.put("availability", "SOMETIMES");
                    return seed.owner().client().post(seed.url("offers"), body);
                }),
                fixture("supplier/offer-create-denied", HttpMethod.POST, SUPPLIER_OFFERS, t -> {
                    SupplierSeed seed = t.seedSupplier();
                    TestUser analyst = t.registerAndLogin("shape-sup-analyst-offer");
                    seed.owner().client().post("/api/organizations/" + seed.org() + "/members",
                            Map.of("email", analyst.email(), "role", "MEMBER"));
                    return analyst.client().post(seed.url("offers"), t.offerBody(null, "Помидоры", false));
                }),
                fixture("supplier/offer-create-product-not-reviewed", HttpMethod.POST, SUPPLIER_OFFERS, t -> {
                    SupplierSeed seed = t.seedSupplier();
                    UUID category = t.insertOfferCategory();
                    UUID other = UUID.randomUUID();
                    t.jdbc.update("insert into supplier (id, name, source_kind, created_at, updated_at, version) "
                            + "values (?, 'Другой', 'SUPPLIER', now(), now(), 0)", other);
                    UUID product = UUID.randomUUID();
                    t.jdbc.update("insert into product (id, category_id, name_ru, base_unit, review_status, created_by_supplier_id, "
                            + "created_at, updated_at, version) values (?, ?, 'Чужой', 'KG', 'UNREVIEWED', ?, now(), now(), 0)",
                            product, category, other);
                    Map<String, Object> body = new java.util.LinkedHashMap<>(t.offerBody(category, "Помидоры", false));
                    body.put("productId", product);
                    return seed.owner().client().post(seed.url("offers"), body);
                }),
                fixture("supplier/offers-list", HttpMethod.GET, SUPPLIER_OFFERS, t -> {
                    SupplierSeed seed = t.seedSupplier();
                    UUID category = t.insertOfferCategory();
                    t.createOffer(seed, t.offerBody(category, "Молоко", true));
                    t.createOffer(seed, t.offerBody(category, "Помидоры", false));
                    return seed.owner().client().get(seed.url("offers"));
                }),
                fixture("supplier/offers-list-empty", HttpMethod.GET, SUPPLIER_OFFERS, t -> {
                    SupplierSeed seed = t.seedSupplier();
                    return seed.owner().client().get(seed.url("offers"));
                }),
                fixture("supplier/offers-list-invalid-sort", HttpMethod.GET, SUPPLIER_OFFERS, t -> {
                    SupplierSeed seed = t.seedSupplier();
                    return seed.owner().client().get(seed.url("offers") + "?sort=price");
                }),
                fixture("supplier/offer-get", HttpMethod.GET, SUPPLIER_OFFER, t -> {
                    SupplierSeed seed = t.seedSupplier();
                    UUID offer = t.createOffer(seed, t.offerBody(t.insertOfferCategory(), "Молоко", true));
                    return seed.owner().client().get(seed.url("offers/" + offer));
                }),
                fixture("supplier/offer-get-needs-update", HttpMethod.GET, SUPPLIER_OFFER, t -> {
                    SupplierSeed seed = t.seedSupplier();
                    Map<String, Object> body = new java.util.LinkedHashMap<>(t.offerBody(t.insertOfferCategory(), "Мука", true));
                    body.put("priceValidUntil", "2020-01-01");
                    UUID offer = t.createOffer(seed, body);
                    return seed.owner().client().get(seed.url("offers/" + offer));
                }),
                fixture("supplier/offer-get-not-found", HttpMethod.GET, SUPPLIER_OFFER, t -> {
                    SupplierSeed seed = t.seedSupplier();
                    return seed.owner().client().get(seed.url("offers/" + UUID.randomUUID()));
                }),
                fixture("supplier/offer-patch", HttpMethod.PATCH, SUPPLIER_OFFER, t -> {
                    SupplierSeed seed = t.seedSupplier();
                    UUID offer = t.createOffer(seed, t.offerBody(t.insertOfferCategory(), "Молоко", true));
                    return seed.owner().client().patch(seed.url("offers/" + offer), Map.of("price",
                            Map.of("amount", Map.of("amount", "9900.00", "currency", "KZT"), "per", "PACK"), "version", 0));
                }),
                fixture("supplier/offer-patch-conflict", HttpMethod.PATCH, SUPPLIER_OFFER, t -> {
                    SupplierSeed seed = t.seedSupplier();
                    UUID offer = t.createOffer(seed, t.offerBody(t.insertOfferCategory(), "Молоко", true));
                    return seed.owner().client().patch(seed.url("offers/" + offer), Map.of("title", "Молоко 2", "version", 7));
                }),
                fixture("supplier/offers-publish", HttpMethod.POST, SUPPLIER_OFFERS + "/publish", t -> {
                    SupplierSeed seed = t.seedSupplier();
                    t.jdbc.update("update supplier set verification_status = 'VERIFIED', published_at = now() where organization_id = ?",
                            t.profileOf(seed));
                    UUID ok = t.createOffer(seed, t.offerBody(t.insertOfferCategory(), "Молоко", true));
                    UUID unknownPrice = t.createOffer(seed, t.offerBody(t.insertOfferCategory(), "Помидоры", false));
                    UUID noCategory = t.createOffer(seed, t.offerBody(null, "Без категории", true));
                    return seed.owner().client().post(seed.url("offers/publish"),
                            Map.of("offerIds", java.util.List.of(ok, unknownPrice, noCategory)));
                }),
                fixture("supplier/offers-archive", HttpMethod.POST, SUPPLIER_OFFERS + "/archive", t -> {
                    SupplierSeed seed = t.seedSupplier();
                    UUID offer = t.createOffer(seed, t.offerBody(null, "Огурцы", true));
                    return seed.owner().client().post(seed.url("offers/archive"), Map.of("offerIds", java.util.List.of(offer)));
                }),
                fixture("supplier/offers-confirm-actuality", HttpMethod.POST, SUPPLIER_OFFERS + "/confirm-actuality", t -> {
                    SupplierSeed seed = t.seedSupplier();
                    UUID offer = t.createOffer(seed, t.offerBody(null, "Молоко", true));
                    return seed.owner().client().post(seed.url("offers/confirm-actuality"),
                            Map.of("offerIds", java.util.List.of(offer)));
                }),
                // M-04 import: an operator uploads a price list of an unmanaged supplier and reviews it
                // D-32 supplier products
                fixture("supplier/product-search", HttpMethod.GET, SUPPLIER_PRODUCTS + "/search", t -> {
                    SupplierSeed seed = t.seedSupplier();
                    String token = "shapesearch" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
                    t.insertVerifiedProduct(t.insertOfferCategory(), "Сметана " + token);
                    return seed.owner().client().get(seed.url("products/search?q=" + token));
                }),
                fixture("supplier/product-search-empty", HttpMethod.GET, SUPPLIER_PRODUCTS + "/search", t -> {
                    SupplierSeed seed = t.seedSupplier();
                    return seed.owner().client().get(seed.url("products/search?q=nothingmatchesthis" + UUID.randomUUID().toString().replace("-", "")));
                }),
                fixture("supplier/product-create", HttpMethod.POST, SUPPLIER_PRODUCTS, t -> {
                    SupplierSeed seed = t.seedSupplier();
                    return seed.owner().client().post(seed.url("products"), Map.of("categoryId", t.insertOfferCategory(),
                            "name", Map.of("ru", "Микрозелень, смесь"), "unbranded", true, "baseUnit", "KG",
                            "imageFileId", t.uploadImage(seed.owner(), seed.org())));
                }),
                fixture("supplier/product-create-already-exists", HttpMethod.POST, SUPPLIER_PRODUCTS, t -> {
                    SupplierSeed seed = t.seedSupplier();
                    UUID category = t.insertOfferCategory();
                    t.insertVerifiedProduct(category, "Микрозелень, смесь");
                    return seed.owner().client().post(seed.url("products"), Map.of("categoryId", category,
                            "name", Map.of("ru", "Микрозелень, смесь"), "unbranded", true, "baseUnit", "KG",
                            "imageFileId", t.uploadImage(seed.owner(), seed.org())));
                }),
                fixture("supplier/product-create-invalid", HttpMethod.POST, SUPPLIER_PRODUCTS, t -> {
                    SupplierSeed seed = t.seedSupplier();
                    return seed.owner().client().post(seed.url("products"), Map.of("categoryId", t.insertOfferCategory(),
                            "name", Map.of("ru", ""), "unbranded", true, "baseUnit", "KG", "imageFileId", t.uploadImage(seed.owner(), seed.org())));
                }),
                // D-32 files: product pictures
                fixture("files/upload-product-image", HttpMethod.POST, FILES, t -> {
                    SupplierSeed seed = t.seedSupplier();
                    return seed.owner().client().send(HttpMethod.POST, "/api/organizations/" + seed.org() + "/files",
                            t.imagePart("smetana.png", RouteWorld.PNG));
                }),
                fixture("files/error-unsupported-media-type", HttpMethod.POST, FILES, t -> {
                    SupplierSeed seed = t.seedSupplier();
                    return seed.owner().client().send(HttpMethod.POST, "/api/organizations/" + seed.org() + "/files",
                            t.imagePart("smetana.jpg", "not a picture".getBytes(StandardCharsets.UTF_8)));
                }),
                fixture("files/error-payload-too-large", HttpMethod.POST, FILES, t -> {
                    SupplierSeed seed = t.seedSupplier();
                    return seed.owner().client().send(HttpMethod.POST, "/api/organizations/" + seed.org() + "/files",
                            t.imagePart("big.png", Arrays.copyOf(RouteWorld.PNG, 2 * 1024 * 1024 + 1)));
                }),
                fixture("files/error-validation-upload", HttpMethod.POST, FILES, t -> {
                    SupplierSeed seed = t.seedSupplier();
                    return seed.owner().client().send(HttpMethod.POST, "/api/organizations/" + seed.org() + "/files",
                            new ApiClient.FilePart("file", "a.png", "image/png", RouteWorld.PNG, Map.of()));
                }),
                fixture("files/error-malformed-purpose", HttpMethod.POST, FILES, t -> {
                    SupplierSeed seed = t.seedSupplier();
                    return seed.owner().client().send(HttpMethod.POST, "/api/organizations/" + seed.org() + "/files",
                            new ApiClient.FilePart("file", "a.png", "image/png", RouteWorld.PNG, Map.of("purpose", "NOT_A_PURPOSE")));
                }),
                // D-32 moderation of products by an operator
                fixture("admin/products-list-unreviewed", HttpMethod.GET, ADMIN_PRODUCTS, t -> {
                    ModerationSeed seed = t.seedModeration();
                    return seed.operator().client().get(ADMIN_PRODUCTS + "?reviewStatus=UNREVIEWED&sort=createdAt,asc&q=" + seed.token());
                }),
                fixture("admin/error-not-found-non-staff", HttpMethod.GET, ADMIN_PRODUCTS,
                        t -> t.seedSupplier().owner().client().get(ADMIN_PRODUCTS)),
                fixture("admin/product-verify", HttpMethod.POST, ADMIN_PRODUCTS + "/{id}/verify", t -> {
                    ModerationSeed seed = t.seedModeration();
                    return seed.operator().client().post(ADMIN_PRODUCTS + "/" + seed.source() + "/verify", null);
                }),
                fixture("admin/product-merge", HttpMethod.POST, ADMIN_PRODUCTS + "/{id}/merge", t -> {
                    ModerationSeed seed = t.seedModeration();
                    return seed.operator().client().post(ADMIN_PRODUCTS + "/" + seed.source() + "/merge",
                            Map.of("intoProductId", seed.target(), "version", 0));
                }),
                fixture("admin/error-archived-reference-merge-repeat", HttpMethod.POST, ADMIN_PRODUCTS + "/{id}/merge", t -> {
                    ModerationSeed seed = t.seedModeration();
                    seed.operator().client().post(ADMIN_PRODUCTS + "/" + seed.source() + "/merge",
                            Map.of("intoProductId", seed.target(), "version", 0));
                    return seed.operator().client().post(ADMIN_PRODUCTS + "/" + seed.source() + "/merge",
                            Map.of("intoProductId", seed.target(), "version", 0));
                }),
                fixture("admin/error-brand-mismatch-merge", HttpMethod.POST, ADMIN_PRODUCTS + "/{id}/merge", t -> {
                    ModerationSeed seed = t.seedModeration();
                    t.jdbc.update("update product set brand = 'Простоквашино' where id = ?", seed.target());
                    return seed.operator().client().post(ADMIN_PRODUCTS + "/" + seed.source() + "/merge",
                            Map.of("intoProductId", seed.target(), "version", 0));
                }),
                fixture("admin/error-concurrent-modification-merge", HttpMethod.POST, ADMIN_PRODUCTS + "/{id}/merge", t -> {
                    ModerationSeed seed = t.seedModeration();
                    return seed.operator().client().post(ADMIN_PRODUCTS + "/" + seed.source() + "/merge",
                            Map.of("intoProductId", seed.target(), "version", 5));
                }),
                fixture("admin/error-validation-failed-merge-self", HttpMethod.POST, ADMIN_PRODUCTS + "/{id}/merge", t -> {
                    ModerationSeed seed = t.seedModeration();
                    return seed.operator().client().post(ADMIN_PRODUCTS + "/" + seed.source() + "/merge",
                            Map.of("intoProductId", seed.source(), "version", 0));
                }),
                fixture("admin/price-imports-list", HttpMethod.GET, ADMIN_IMPORTS, t -> {
                    ImportSeed seed = t.seedImport(false);
                    return seed.operator().client().get(seed.imports() + "?page=0&size=20&sort=createdAt,desc");
                }),
                fixture("admin/price-import-create", HttpMethod.POST, ADMIN_IMPORTS, t -> {
                    ImportSeed seed = t.seedImport(false);
                    return seed.operator().client().send(HttpMethod.POST, seed.imports(), seed.file("create.csv"));
                }),
                fixture("admin/price-import-get", HttpMethod.GET, ADMIN_IMPORT, t -> {
                    ImportSeed seed = t.seedImport(true);
                    return seed.operator().client().get(seed.imports() + "/" + seed.importId());
                }),
                fixture("admin/price-import-mapping-put", HttpMethod.PUT, ADMIN_IMPORT + "/mapping", t -> {
                    ImportSeed seed = t.seedImport(false);
                    return seed.operator().client().send(HttpMethod.PUT, seed.imports() + "/" + seed.importId() + "/mapping",
                            seed.confirmedMapping(seed.version()));
                }),
                fixture("admin/price-import-rows", HttpMethod.GET, ADMIN_IMPORT + "/rows", t -> {
                    ImportSeed seed = t.seedImport(true);
                    return seed.operator().client().get(seed.imports() + "/" + seed.importId() + "/rows");
                }),
                fixture("admin/price-import-row-patch", HttpMethod.PATCH, ADMIN_IMPORT + "/rows/{rowId}", t -> {
                    ImportSeed seed = t.seedImport(true);
                    return seed.operator().client().patch(seed.imports() + "/" + seed.importId() + "/rows/" + seed.firstRow(),
                            Map.of("acknowledged", true, "version", 0));
                }),
                fixture("admin/price-import-rows-bulk", HttpMethod.POST, ADMIN_IMPORT + "/rows/bulk", t -> {
                    ImportSeed seed = t.seedImport(true);
                    return seed.operator().client().post(seed.imports() + "/" + seed.importId() + "/rows/bulk",
                            Map.of("rowIds", seed.rowIds(), "operation", "EXCLUDE"));
                }),
                fixture("admin/price-import-publish", HttpMethod.POST, ADMIN_IMPORT + "/publish", t -> {
                    ImportSeed seed = t.seedImport(true);
                    seed.operator().client().withHeader("Idempotency-Key", UUID.randomUUID().toString());
                    return seed.operator().client().post(seed.imports() + "/" + seed.importId() + "/publish",
                            Map.of("version", seed.version()));
                }),
                // contract: `DELETE /api/admin/suppliers/{supplierId}/price-imports/{id}` -> `204`
                bodyless("admin/price-import-cancel", "DELETE /api/admin/suppliers/{supplierId}/price-imports/{id}", 204,
                        HttpMethod.DELETE, ADMIN_IMPORT, t -> {
                            ImportSeed seed = t.seedImport(false);
                            return seed.operator().client().delete(seed.imports() + "/" + seed.importId());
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
    /** D-36: a search request of the café through the API; returns its id and the id of its first candidate. */
    private String[] makeSourcingRequest(TestUser owner, UUID org) throws Exception {
        String made = body(owner.client().post("/api/organizations/" + org + "/sourcing-requests", Map.of("query", "сливки 33 % 1 л")));
        JsonNode created = json.readTree(made);
        return new String[] {created.path("id").asString(), created.path("candidates").get(0).path("id").asString()};
    }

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

    private static final String SUPPLIER_PROFILE = ORG.replace("organizationId", "supplierOrgId") + "/supplier/profile"; // M-03 supplier
    private static final String SUPPLIER_DELIVERY_TERMS = ORG.replace("organizationId", "supplierOrgId") + "/supplier/delivery-terms"; // M-03 supplier

    private static final String SUPPLIER_OFFERS = ORG.replace("organizationId", "supplierOrgId") + "/supplier/offers"; // M-03 offers
    private static final String SUPPLIER_OFFER = SUPPLIER_OFFERS + "/{offerId}"; // M-03 offers
    private static final String SUPPLIER_PRODUCTS = ORG.replace("organizationId", "supplierOrgId") + "/supplier/products"; // D-32 products
    private static final String FILES = ORG + "/files"; // D-32 files
    private static final String ADMIN_PRODUCTS = "/api/admin/products"; // D-32 moderation
    private static final String ADMIN_IMPORTS = "/api/admin/suppliers/{supplierId}/price-imports"; // M-04 import
    private static final String ADMIN_IMPORT = ADMIN_IMPORTS + "/{importId}"; // M-04 import

    /** M-03 offers: a category of the dictionary for the offers of a scenario. */
    private UUID insertOfferCategory() {
        return insertCategory(null, "cat-" + UUID.randomUUID(), "Категория " + UUID.randomUUID(), null, 0, "[]", false);
    }

    /** M-03 offers: a valid {@code OfferInput}; without an amount the price is unknown ("цена по запросу"). */
    private Map<String, Object> offerBody(UUID category, String title, boolean knownPrice) {
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("title", title);
        if (category != null) {
            body.put("categoryId", category);
        }
        body.put("pack", Map.of("kind", "CRATE", "innerCount", 12, "content", Map.of("value", "1", "unit", "L")));
        java.util.Map<String, Object> price = new java.util.LinkedHashMap<>();
        price.put("amount", knownPrice ? Map.of("amount", "9600.00", "currency", "KZT") : null);
        price.put("per", "PACK");
        body.put("price", price);
        body.put("availability", knownPrice ? "CONFIRMED" : "UNKNOWN");
        return body;
    }

    private UUID createOffer(SupplierSeed seed, Map<String, Object> body) throws Exception {
        return UUID.fromString(com.jayway.jsonpath.JsonPath.read(body(seed.owner().client().post(seed.url("offers"), body)), "$.id"));
    }

    /** The organization of the supplier, once its profile exists (an offer makes it). */
    private UUID profileOf(SupplierSeed seed) throws Exception {
        seed.owner().client().get(seed.url("profile"));
        return seed.org();
    }

    /**
     * M-04 import: an operator, a supplier nobody manages, a product, and a price list of two rows uploaded by the operator.
     * {@code confirmed}: the operator has also confirmed the mapping (the price is for a pack), which reads the rows again.
     * The header names are the ones of the fixtures, because {@code raw} has the headers of the file as its keys.
     */
    private record ImportSeed(TestUser operator, UUID supplier, String importId, java.util.List<UUID> rowIds, long version) {

        String imports() {
            return "/api/admin/suppliers/" + supplier + "/price-imports";
        }

        UUID firstRow() {
            return rowIds.getFirst();
        }

        ApiClient.FilePart file(String name) {
            String text = "Наименование;Артикул;Фасовка;Цена\nМолоко " + UUID.randomUUID() + ";SK-9;12х1 л;9600\n";
            return new ApiClient.FilePart("file", name, "text/csv", text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }

        Map<String, Object> confirmedMapping(long currentVersion) {
            return Map.of("headerRow", 1, "version", currentVersion, "mapping", Map.of("title", 0, "sku", 1, "packText", 2,
                    "price", 3, "pricePer", Map.of("fixed", "PACK")));
        }
    }

    private ImportSeed seedImport(boolean confirmed) throws Exception {
        TestUser operator = registerAndLogin("shape-operator");
        jdbc.update("insert into staff_member (user_id, role, created_at) values (?, 'OPERATOR', now())", operator.id());
        UUID supplier = UUID.randomUUID();
        jdbc.update("insert into supplier (id, name, published_at, source_kind, created_at, updated_at, version) "
                + "values (?, ?, now(), 'OPERATOR', now(), now(), 0)", supplier, "Поставщик " + supplier);
        UUID category = insertCategory(null, "cat-" + UUID.randomUUID(), "Категория " + UUID.randomUUID(), null, 0, "[]", false);
        String token = "Молоко " + UUID.randomUUID();
        jdbc.update("insert into product (id, category_id, name_ru, base_unit, created_at, updated_at, version) "
                + "values (?, ?, ?, 'L', now(), now(), 0)", UUID.randomUUID(), category, token);
        String text = "Наименование;Артикул;Фасовка;Цена\n" + token + ";SK-1;12х1 л;9600\nКвазар " + UUID.randomUUID() + ";SK-2;ящик 6 кг;\n";
        String imports = "/api/admin/suppliers/" + supplier + "/price-imports";
        String id = com.jayway.jsonpath.JsonPath.read(body(operator.client().send(HttpMethod.POST, imports, new ApiClient.FilePart(
                "file", "price.csv", "text/csv", text.getBytes(java.nio.charset.StandardCharsets.UTF_8)))), "$.id");
        ImportSeed plain = new ImportSeed(operator, supplier, id, java.util.List.of(), versionOf(operator, imports, id));
        if (confirmed) {
            operator.client().send(HttpMethod.PUT, imports + "/" + id + "/mapping", plain.confirmedMapping(plain.version()));
        }
        java.util.List<String> rows = com.jayway.jsonpath.JsonPath.read(body(operator.client().get(imports + "/" + id + "/rows")),
                "$.items[*].id");
        return new ImportSeed(operator, supplier, id, rows.stream().map(UUID::fromString).toList(), versionOf(operator, imports, id));
    }

    private long versionOf(TestUser operator, String imports, String id) throws Exception {
        return ((Number) com.jayway.jsonpath.JsonPath.read(body(operator.client().get(imports + "/" + id)), "$.version")).longValue();
    }

    /** D-32: a product picture upload as a form. */
    private ApiClient.FilePart imagePart(String name, byte[] content) {
        return new ApiClient.FilePart("file", name, "image/png", content, Map.of("purpose", "PRODUCT_IMAGE"));
    }

    /** D-32: a real upload of a product picture through the API; the id of the file. */
    private String uploadImage(TestUser who, UUID organization) throws Exception {
        return com.jayway.jsonpath.JsonPath.read(body(who.client().send(HttpMethod.POST, "/api/organizations/" + organization + "/files",
                imagePart("p.png", RouteWorld.PNG))), "$.id");
    }

    private UUID insertVerifiedProduct(UUID category, String name) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into product (id, category_id, name_ru, base_unit, created_at, updated_at, version) "
                + "values (?, ?, ?, 'L', now(), now(), 0)", id, category, name);
        return id;
    }

    /**
     * D-32: an operator; a supplier organization whose owner made a product (so it is UNREVIEWED with an origin) and an offer
     * on it; and a verified product to merge it into. {@code token} is in the names, so a list can be narrowed to this seed.
     */
    private record ModerationSeed(TestUser operator, UUID source, UUID target, String token) {
    }

    private ModerationSeed seedModeration() throws Exception {
        TestUser operator = registerAndLogin("shape-moderator");
        jdbc.update("insert into staff_member (user_id, role, created_at) values (?, 'OPERATOR', now())", operator.id());
        SupplierSeed seed = seedSupplier();
        UUID category = insertOfferCategory();
        String token = "shapemod" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        UUID source = UUID.fromString(com.jayway.jsonpath.JsonPath.read(body(seed.owner().client().post(seed.url("products"),
                Map.of("categoryId", category, "name", Map.of("ru", "Молоко " + token), "unbranded", true, "baseUnit", "L",
                        "imageFileId", uploadImage(seed.owner(), seed.org())))), "$.id"));
        Map<String, Object> offer = new java.util.LinkedHashMap<>(offerBody(category, "Молоко " + token, true));
        offer.put("productId", source);
        seed.owner().client().post(seed.url("offers"), offer);
        UUID target = insertVerifiedProduct(category, "Молоко 3,2 % " + token);
        return new ModerationSeed(operator, source, target, token);
    }

    /** M-03 supplier: a supplier organization (the owner logged in) and four delivery zones to fill the terms with. */
    private record SupplierSeed(TestUser owner, UUID org, java.util.List<UUID> zones) {
        String url(String path) {
            return "/api/organizations/" + org + "/supplier/" + path;
        }
    }

    private SupplierSeed seedSupplier() throws Exception {
        TestUser owner = registerAndLogin("shape-supplier");
        UUID org = createOrganization(owner, "Поставщик", "SUPPLIER");
        java.util.List<UUID> zones = java.util.stream.IntStream.range(0, 4)
                .mapToObj(i -> insertDeliveryZone("Shape supplier zone " + i + " " + UUID.randomUUID(), null, false))
                // the terms list zones by id (as the database orders uuids): the first one is a FREE_FROM, whose shape the
                // comparison takes for all the elements of the list
                .sorted(java.util.Comparator.comparing(UUID::toString)).toList();
        return new SupplierSeed(owner, org, zones);
    }

    private static Map<String, Object> money(String amount) {
        return Map.of("amount", amount, "currency", "KZT");
    }

    private static Map<String, Object> zoneTerms(UUID zoneId, Map<String, Object> cost, Integer leadTimeDays,
            java.util.List<String> deliveryDays, String cutoffTime) {
        Map<String, Object> zone = new java.util.LinkedHashMap<>();
        zone.put("zoneId", zoneId);
        zone.put("cost", cost);
        zone.put("leadTimeDays", leadTimeDays);
        zone.put("deliveryDays", deliveryDays);
        zone.put("cutoffTime", cutoffTime);
        return zone;
    }

    /** M-02 catalog: a café with a branch in a zone and one product of its own category, with a known and an unknown price. */
    private record CatalogSeed(TestUser owner, UUID org, UUID branch, UUID category, UUID product) {
        String productsUrl() {
            return "/api/organizations/" + org + "/catalog/products";
        }

        String cartUrl() { // D-33 cart
            return "/api/organizations/" + org + "/cart?branchId=" + branch;
        }

        String lineUrl(UUID offer) { // D-33 cart
            return lineUrl(offer, branch);
        }

        String lineUrl(UUID offer, UUID branchId) { // D-33 cart
            return "/api/organizations/" + org + "/cart/lines/" + offer + "?branchId=" + branchId;
        }

        String previewUrl() { // D-33 checkout
            return "/api/organizations/" + org + "/cart/checkout-preview?branchId=" + branch;
        }

        String pickupUrl(UUID supplier) { // D-38 pickup
            return "/api/organizations/" + org + "/cart/suppliers/" + supplier + "/pickup?branchId=" + branch;
        }

        String purchasesUrl() { // M-09 purchases
            return "/api/organizations/" + org + "/purchases";
        }

        String subOrderUrl(UUID[] ids) { // M-09 purchases
            return purchasesUrl() + "/" + ids[0] + "/sub-orders/" + ids[1];
        }

        String marksUrl() { // D-35 my suppliers and the black list
            return "/api/organizations/" + org + "/supplier-marks";
        }

        String catalogUrl() { // M-03 café catalog
            return "/api/organizations/" + org + "/catalog";
        }
    }

    /** D-33: the supplier of the seed gets its terms and the cart gets 12 packs of the offer with a known price. */
    private void fillCart(CatalogSeed seed) throws Exception {
        describeSupplier(seed, supplierOf(seed));
        seed.owner().client().send(HttpMethod.PUT, seed.lineUrl(offerOf(seed, false)), Map.of("quantity", "12"));
    }

    private String fingerprintOf(CatalogSeed seed) throws Exception {
        return com.jayway.jsonpath.JsonPath.read(body(seed.owner().client().post(seed.previewUrl(), null)), "$.fingerprint");
    }

    private ResultActions checkoutRequest(CatalogSeed seed, String plan, String fingerprint, String date) throws Exception {
        return seed.owner().client().withHeader("Idempotency-Key", UUID.randomUUID().toString())
                .post("/api/organizations/" + seed.org() + "/cart/checkout?branchId=" + seed.branch(),
                        Map.of("plan", plan, "fingerprint", fingerprint, "desiredDeliveryDate", date));
    }

    private ResultActions checkoutWithAddresses(CatalogSeed seed, String fingerprint, Map<String, Object> common,
            List<Map<String, Object>> perSupplier) throws Exception {
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("plan", "AS_IS");
        body.put("fingerprint", fingerprint);
        body.put("desiredDeliveryDate", "2099-01-01");
        if (common != null) {
            body.put("deliveryAddress", common);
        }
        if (perSupplier != null) {
            body.put("supplierDeliveryAddresses", perSupplier);
        }
        return seed.owner().client().withHeader("Idempotency-Key", UUID.randomUUID().toString())
                .post("/api/organizations/" + seed.org() + "/cart/checkout?branchId=" + seed.branch(), body);
    }

    /** M-09: a purchase of the seeded café: its id and the id of its first sub-order. */
    private UUID[] purchaseOf(CatalogSeed seed) throws Exception {
        fillCart(seed);
        String purchase = body(checkoutRequest(seed, "AS_IS", fingerprintOf(seed), "2099-01-01"));
        return new UUID[] {UUID.fromString(com.jayway.jsonpath.JsonPath.read(purchase, "$.id")),
                UUID.fromString(com.jayway.jsonpath.JsonPath.read(purchase, "$.subOrders[0].id"))};
    }

    private long subOrderVersion(CatalogSeed seed, UUID[] ids) throws Exception {
        Number version = com.jayway.jsonpath.JsonPath.read(body(seed.owner().client().get(seed.purchasesUrl() + "/" + ids[0])),
                "$.subOrders[0].version");
        return version.longValue();
    }

    private ResultActions markRequest(CatalogSeed seed, UUID[] ids, Map<String, Object> mark) throws Exception {
        Map<String, Object> body = new java.util.LinkedHashMap<>(mark);
        body.put("version", subOrderVersion(seed, ids));
        return seed.owner().client().post(seed.subOrderUrl(ids) + "/marks", body);
    }

    private void mark(CatalogSeed seed, UUID[] ids, Map<String, Object> mark) throws Exception {
        markRequest(seed, ids, mark).andReturn();
    }

    /** M-03 café catalog: the supplier of the seeded offers. */
    /** D-35: a product of another brand with the same name and the same fat, offered by the seeded supplier: a "similar product". */
    private void addSimilarProduct(CatalogSeed seed) {
        UUID product = UUID.randomUUID();
        jdbc.update("insert into product (id, category_id, name_ru, brand, base_unit, attributes, created_at, updated_at, version) "
                + "values (?, ?, 'Молоко 3,2 %', 'Простор', 'L', cast('[{\"key\":\"fat_percent\",\"value\":\"3.2\"}]' as jsonb), "
                + "now(), now(), 0)", product, seed.category());
        jdbc.update("insert into offer (id, supplier_id, product_id, title, pack_kind, pack_inner_count, pack_content_value, "
                + "pack_content_unit, price_amount, price_currency, price_per, price_status, status, visibility, source_kind, "
                + "created_at, updated_at, version) values (?, ?, ?, 'Молоко', 'BOX', 1, 1, 'L', 900, 'KZT', 'PACK', 'FROM_SOURCE', "
                + "'PUBLISHED', 'PUBLIC', 'SUPPLIER', now(), now(), 0)", UUID.randomUUID(), supplierOf(seed), product);
    }

    private UUID supplierOf(CatalogSeed seed) {
        return jdbc.queryForObject("select supplier_id from offer where product_id = ? limit 1", UUID.class, seed.product());
    }

    /** M-03 café catalog: an offer of the seeded product, the one with an unknown price or the one with a known price. */
    private UUID offerOf(CatalogSeed seed, boolean unknownPrice) {
        return jdbc.queryForObject("select id from offer where product_id = ? and (price_amount is null) = ? limit 1", UUID.class,
                seed.product(), unknownPrice);
    }

    /**
     * M-03 café catalog: fills in the profile and the delivery terms of the seeded supplier the way the contract shows them:
     * free from a threshold, a minimum order, contacts, a category. The comparison takes the first element of the fixture's
     * list for every element of the real one, and the cost rule is a union, so the zone is a {@code FREE_FROM}.
     */
    private void describeSupplier(CatalogSeed seed, UUID supplier) {
        jdbc.update("update supplier set legal_name = 'ТОО Алатау Молоко', bin = '123456789012', description_ru = 'Молочная продукция', "
                + "verification_status = 'VERIFIED', source_kind = 'SUPPLIER', contacts = cast(? as jsonb) where id = ?",
                "[{\"kind\":\"WHATSAPP\",\"value\":\"+77010000001\",\"label\":\"Отдел продаж\",\"preferred\":true}]", supplier);
        jdbc.update("insert into supplier_category (supplier_id, category_id) values (?, ?)", supplier, seed.category());
        jdbc.update("update delivery_terms set min_order_kind = 'AMOUNT', min_order_amount = 15000, min_order_currency = 'KZT', "
                + "min_order_includes_delivery = 'NO', notes_ru = 'Доставка по будням', source_kind = 'SUPPLIER' where supplier_id = ?",
                supplier);
        jdbc.update("update delivery_zone_terms set cost_kind = 'FREE_FROM', threshold_amount = 30000, otherwise_amount = 2000, "
                + "currency = 'KZT', lead_time_days = 1, delivery_days = array['MON', 'WED']::varchar(3)[], cutoff_time = '14:00' "
                + "where supplier_id = ?", supplier);
    }

    private CatalogSeed seedCatalog() throws Exception {
        TestUser owner = registerAndLogin("shape-catalog");
        UUID org = createOrganization(owner, "Cafe", "CAFE");
        UUID zone = insertDeliveryZone("Shape zone " + UUID.randomUUID(), null, false);
        UUID branch = UUID.fromString(com.jayway.jsonpath.JsonPath.read(body(owner.client().post(
                "/api/organizations/" + org + "/branches", Map.of("name", "Филиал",
                        "address", Map.of("city", "ALMATY", "street", "ул. Абая", "building", "10"), "deliveryZoneId", zone))),
                "$.id"));
        UUID category = UUID.randomUUID();
        jdbc.update("insert into category (id, slug, name_ru, name_kk, attribute_defs, created_at, updated_at, version) "
                + "values (?, ?, 'Молочные продукты', 'Сүт өнімдері', cast(? as jsonb), now(), now(), 0)", category, "c-" + category,
                "[{\"key\":\"fat_percent\",\"name\":{\"ru\":\"Жирность\"},\"type\":\"NUMBER\",\"unit\":\"%\",\"options\":null,"
                        + "\"filterable\":true,\"matchRelevant\":true},{\"key\":\"treatment\",\"name\":{\"ru\":\"Обработка\"},"
                        + "\"type\":\"ENUM\",\"options\":[{\"value\":\"uht\",\"label\":{\"ru\":\"ультрапастеризованное\"}}],"
                        + "\"filterable\":true,\"matchRelevant\":false}]");
        UUID supplier = UUID.randomUUID();
        jdbc.update("insert into supplier (id, name, published_at, source_kind, created_at, updated_at, version) "
                + "values (?, 'Поставщик', now(), 'OPERATOR', now(), now(), 0)", supplier);
        jdbc.update("insert into delivery_terms (supplier_id, source_kind, created_at, updated_at, version) "
                + "values (?, 'OPERATOR', now(), now(), 0)", supplier);
        jdbc.update("insert into delivery_zone_terms (id, supplier_id, zone_id) values (?, ?, ?)", UUID.randomUUID(), supplier, zone);
        UUID product = UUID.randomUUID();
        jdbc.update("insert into product (id, category_id, name_ru, brand, base_unit, description_ru, attributes, created_at, "
                + "updated_at, version) values (?, ?, 'Молоко 3,2 %', 'Алатау', 'L', 'Описание', "
                + "cast('[{\"key\":\"fat_percent\",\"value\":\"3.2\"}]' as jsonb), now(), now(), 0)", product, category);
        for (String price : new String[] {"1100.00", null}) {
            jdbc.update("insert into offer (id, supplier_id, product_id, title, pack_kind, pack_inner_count, pack_content_value, "
                    + "pack_content_unit, price_amount, price_currency, price_per, price_status, status, visibility, source_kind, "
                    + "created_at, updated_at, version) values (?, ?, ?, 'Молоко', 'BOX', 1, 1, 'L', cast(? as numeric), ?, 'PACK', ?, "
                    + "'PUBLISHED', 'PUBLIC', 'SUPPLIER', now(), now(), 0)", UUID.randomUUID(), supplier, product, price,
                    price == null ? null : "KZT", price == null ? "UNKNOWN" : "FROM_SOURCE");
        }
        return new CatalogSeed(owner, org, branch, category, product);
    }

    /** D-40: the statistics of a supplier organization that has nothing yet (its profile is made on the first read). */
    private ResultActions supplierAnalytics(String label, String query) throws Exception {
        TestUser owner = registerAndLogin(label);
        UUID org = createOrganization(owner, "Supplier", "SUPPLIER");
        return owner.client().get("/api/organizations/" + org + "/supplier/analytics" + query);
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
