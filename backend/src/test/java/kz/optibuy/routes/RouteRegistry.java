package kz.optibuy.routes;

import static org.springframework.http.HttpMethod.DELETE;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.PATCH;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpMethod.PUT;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import kz.optibuy.identity.Permission;

/**
 * Every API route and what it promises. A controller route that is not here fails the build, see
 * {@code RouteRegistryCoverageTests}, and every entry is run through {@code RouteChecks}.
 * <p>
 * A PR that adds or changes a route updates this list in the same PR ({@code AGENTS.md}). How to write an
 * entry: {@code docs/architecture/backend.md}, "Реестр маршрутов".
 */
public final class RouteRegistry {

    private static final String ORGANIZATION = "/api/organizations/{organizationId}";
    private static final String BRANCHES = ORGANIZATION + "/branches";
    private static final String CATALOG_PRODUCTS = ORGANIZATION + "/catalog/products"; // M-02 catalog
    private static final String CATALOG = ORGANIZATION + "/catalog"; // M-03 café catalog
    private static final String SUPPLIER_PROFILE = "/api/organizations/{supplierOrgId}/supplier/profile"; // M-03 supplier cabinet
    private static final String SUPPLIER_DELIVERY_TERMS = "/api/organizations/{supplierOrgId}/supplier/delivery-terms"; // M-03 supplier cabinet
    private static final String SUPPLIER_OFFERS = "/api/organizations/{supplierOrgId}/supplier/offers"; // M-03 supplier offers
    private static final String SUPPLIER_OFFER = SUPPLIER_OFFERS + "/{offerId}"; // M-03 supplier offers
    private static final String SUPPLIER_PRODUCTS = "/api/organizations/{supplierOrgId}/supplier/products"; // D-32 supplier products
    private static final String FILES = ORGANIZATION + "/files"; // D-32 files
    private static final String ADMIN = "/api/admin"; // D-42 admin panel
    private static final String ADMIN_PRODUCTS = "/api/admin/products"; // D-32 moderation
    private static final String ADMIN_SUPPLIERS = "/api/admin/suppliers"; // D-42 catalog
    private static final String ADMIN_OFFERS = "/api/admin/offers"; // D-42 catalog
    private static final String ADMIN_IMPORTS = "/api/admin/suppliers/{supplierId}/price-imports"; // M-04 import
    private static final String ADMIN_IMPORT = ADMIN_IMPORTS + "/{importId}"; // M-04 import
    private static final String SUPPLIER_MARKS = ORGANIZATION + "/supplier-marks"; // D-35 my suppliers and black list
    private static final String CART = ORGANIZATION + "/cart"; // D-33 cart
    private static final String PURCHASES = ORGANIZATION + "/purchases"; // M-09 purchases
    private static final String PURCHASE = PURCHASES + "/{purchaseId}"; // M-09 purchases
    private static final String SUB_ORDER = PURCHASE + "/sub-orders/{subOrderId}"; // M-09 purchases
    private static final String SOURCING = ORGANIZATION + "/sourcing-requests"; // D-36 search for a supplier outside the platform
    private static final String SUPPLIER_ANALYTICS = "/api/organizations/{supplierOrgId}/supplier/analytics"; // D-40 statistics of a supplier
    private static final String INSIGHTS = "/api/organizations/{cafeOrgId}/insights"; // D-40 the year of a cafe

    public static final List<RouteEntry> ALL = List.of(
            // ------------------------------------------------------------ public
            RouteEntry.publicRoute(GET, "/api/auth/csrf", 200, w -> RouteRequest.of("/api/auth/csrf")),
            RouteEntry.publicRoute(POST, "/api/auth/register", 201, w -> RouteRequest.of("/api/auth/register",
                    Map.of("email", RouteWorld.uniqueEmail(), "password", RouteWorld.PASSWORD, "displayName", "Route Check"))),
            // D-42: the form of the landing
            RouteEntry.publicRoute(POST, "/api/public/applications", 202, w -> RouteRequest.of("/api/public/applications",
                    Map.of("phone", "8 (701) 123-45-67", "email", RouteWorld.uniqueEmail(), "organizationName", "Route Cafe",
                            "clientType", "CAFE"))),
            RouteEntry.publicRoute(POST, "/api/auth/login", 200, w -> RouteRequest.of("/api/auth/login",
                    Map.of("email", w.registeredEmail, "password", RouteWorld.PASSWORD))),
            RouteEntry.publicRoute(POST, "/api/auth/logout", 204, w -> RouteRequest.of("/api/auth/logout")).handledByFilter(),

            // ------------------------------------------------------------ any logged-in user, own data only
            RouteEntry.authenticated(GET, "/api/auth/me", 200, w -> RouteRequest.of("/api/auth/me")),
            RouteEntry.authenticated(PATCH, "/api/auth/me", 200, w -> RouteRequest.of("/api/auth/me",
                    Map.of("displayName", "Renamed " + UUID.randomUUID(), "phone", "+77011234567")))
                    .withoutVersion("D-42: the own profile, one row of the signed-in user, the last write wins"),
            RouteEntry.authenticated(POST, "/api/auth/me/password", 204, w -> RouteRequest.of("/api/auth/me/password",
                    Map.of("currentPassword", RouteWorld.PASSWORD, "newPassword", "another correct horse battery"))),
            RouteEntry.authenticated(PUT, "/api/auth/me/tour", 200, w -> RouteRequest.of("/api/auth/me/tour",
                    Map.of("active", true, "seen", List.of("catalog"))))
                    .withoutVersion("D-31: last write wins, no version"), // own row only
            // D-40 pseudonymous analytics: a user-level route, no organization; the data of a user is the user's pseudonym only
            RouteEntry.authenticated(POST, "/api/analytics/batch", 202, w -> RouteRequest.of("/api/analytics/batch",
                    Map.of("events", List.of(Map.of("name", "PAGE_VIEW", "at", "2026-11-22T10:15:30Z", "page", "/catalog/[product-id]",
                            "role", "CAFE", "durationMs", 12000))))),
            RouteEntry.authenticated(POST, "/api/analytics/rating", 204, w -> RouteRequest.of("/api/analytics/rating",
                    Map.of("rating", "GOOD", "context", "CHECKOUT"))),
            RouteEntry.authenticated(POST, "/api/organizations", 201, w -> RouteRequest.of("/api/organizations",
                    Map.of("name", "Route Check " + UUID.randomUUID(), "type", "CAFE"))),
            RouteEntry.authenticated(GET, "/api/organizations", 200, w -> RouteRequest.of("/api/organizations?page=0&size=20&sort=createdAt,desc")),

            // ------------------------------------------------------------ one organization
            RouteEntry.organization(GET, ORGANIZATION, Permission.ORGANIZATION_READ, 200,
                    w -> RouteRequest.of("/api/organizations/" + w.organization)),
            RouteEntry.organization(PATCH, ORGANIZATION, Permission.ORGANIZATION_UPDATE, 200,
                    w -> RouteRequest.of("/api/organizations/" + w.organization,
                            Map.of("name", "Renamed " + UUID.randomUUID(), "version", w.organizationVersion()))),
            RouteEntry.organization(GET, ORGANIZATION + "/members", Permission.MEMBERS_READ, 200,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/members?page=0&size=20&sort=joinedAt,desc")),
            RouteEntry.organization(POST, ORGANIZATION + "/members", Permission.MEMBERS_MANAGE, 201,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/members",
                            Map.of("email", w.registeredEmail, "role", "MEMBER"))),
            RouteEntry.organization(DELETE, ORGANIZATION + "/members/{membershipId}", Permission.MEMBERS_MANAGE, 204,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/members/" + w.removableMembership)),

            // ------------------------------------------------------------ branches of a cafe
            RouteEntry.organization(GET, BRANCHES, Permission.ORGANIZATION_READ, 200,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/branches?archived=false")),
            RouteEntry.organization(POST, BRANCHES, Permission.BRANCHES_MANAGE, 201,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/branches",
                            Map.of("name", "Новый филиал " + UUID.randomUUID(),
                                    "address", Map.of("city", "ALMATY", "street", "ул. Абая", "building", "10")))),
            RouteEntry.organization(PATCH, BRANCHES + "/{branchId}", Permission.BRANCHES_MANAGE, 200,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/branches/" + w.branch(),
                            Map.of("name", "Переименован " + UUID.randomUUID(), "version", w.branchVersion(w.branch())))),
            RouteEntry.organization(POST, BRANCHES + "/{branchId}/archive", Permission.BRANCHES_MANAGE, 200,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/branches/" + w.disposableBranch() + "/archive")),
            RouteEntry.organization(POST, BRANCHES + "/{branchId}/restore", Permission.BRANCHES_MANAGE, 200,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/branches/" + w.archivedBranch() + "/restore")),

            // M-02 reference: dictionaries for any signed-in user, no organization data
            RouteEntry.authenticated(GET, "/api/reference/categories", 200, w -> RouteRequest.of("/api/reference/categories")),
            RouteEntry.authenticated(GET, "/api/reference/units", 200, w -> RouteRequest.of("/api/reference/units")),
            RouteEntry.authenticated(GET, "/api/reference/delivery-zones", 200, w -> RouteRequest.of("/api/reference/delivery-zones")),

            // ------------------------------------------------------------ M-02 catalog: products of a café
            // The products belong to nobody (a shared catalog); the branch in the query is the café's own and has a test of its own.
            RouteEntry.organization(GET, CATALOG_PRODUCTS, Permission.CATALOG_READ, 200,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/catalog/products?branchId=" + w.branch())).sharedList(),
            RouteEntry.organization(GET, CATALOG_PRODUCTS + "/{productId}", Permission.CATALOG_READ, 200,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/catalog/products/" + w.catalogProduct()
                            + "?branchId=" + w.branch())).sharedObject("productId"),

            RouteEntry.organization(GET, CATALOG_PRODUCTS + "/{productId}/similar", Permission.CATALOG_READ, 200,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/catalog/products/" + w.catalogProduct()
                            + "/similar?branchId=" + w.branch())).sharedObject("productId"),

            // ------------------------------------------------------------ M-03 café catalog: offers and suppliers
            // Offers, suppliers and their lists belong to nobody (a shared catalog; the café's own private offers are in
            // CatalogOffersApiTests); the branch in the query is the café's own and has a test of its own.
            RouteEntry.organization(GET, CATALOG_PRODUCTS + "/{productId}/offers", Permission.CATALOG_READ, 200,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/catalog/products/" + w.catalogProduct()
                            + "/offers?branchId=" + w.branch())).sharedList().sharedObject("productId"),
            RouteEntry.organization(GET, CATALOG + "/offers/{offerId}", Permission.CATALOG_READ, 200,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/catalog/offers/" + w.catalogOffer()
                            + "?branchId=" + w.branch())).sharedObject("offerId"),
            RouteEntry.organization(GET, CATALOG + "/suppliers", Permission.CATALOG_READ, 200,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/catalog/suppliers?branchId=" + w.branch())).sharedList(),
            RouteEntry.organization(GET, CATALOG + "/suppliers/{supplierId}", Permission.CATALOG_READ, 200,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/catalog/suppliers/" + w.catalogSupplier()
                            + "?branchId=" + w.branch())).sharedObject("supplierId"),
            RouteEntry.organization(GET, CATALOG + "/suppliers/{supplierId}/offers", Permission.CATALOG_READ, 200,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/catalog/suppliers/" + w.catalogSupplier()
                            + "/offers?branchId=" + w.branch())).sharedList().sharedObject("supplierId"),
            RouteEntry.organization(GET, CATALOG + "/suppliers/{supplierId}/documents", Permission.CATALOG_READ, 200,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/catalog/suppliers/" + w.catalogSupplier()
                            + "/documents")).sharedObject("supplierId"),

            // ------------------------------------------------------------ M-03 supplier cabinet
            // The world of these routes is a supplier organization (RouteChecks). The first read makes the profile, so a
            // fixture reads the version first: the route itself then writes nothing on a GET.
            RouteEntry.organization(GET, SUPPLIER_PROFILE, Permission.SUPPLIER_DATA_READ, 200,
                    w -> {
                        w.supplierProfileVersion();
                        return RouteRequest.of("/api/organizations/" + w.organization + "/supplier/profile");
                    }),
            RouteEntry.organization(PATCH, SUPPLIER_PROFILE, Permission.PROFILE_MANAGE, 200,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/supplier/profile",
                            Map.of("description", Map.of("ru", "Овощи и фрукты " + UUID.randomUUID()),
                                    "version", w.supplierProfileVersion()))),
            RouteEntry.organization(GET, SUPPLIER_DELIVERY_TERMS, Permission.SUPPLIER_DATA_READ, 200,
                    w -> {
                        w.deliveryTermsVersion();
                        return RouteRequest.of("/api/organizations/" + w.organization + "/supplier/delivery-terms");
                    }),
            RouteEntry.organization(PUT, SUPPLIER_DELIVERY_TERMS, Permission.DELIVERY_MANAGE, 200,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/supplier/delivery-terms",
                            Map.of("zones", List.of(Map.of("zoneId", w.deliveryZone(), "cost", Map.of("kind", "UNKNOWN"))),
                                    "minimumOrder", Map.of("kind", "NONE"),
                                    "version", w.deliveryTermsVersion()))),

            // ------------------------------------------------------------ M-04 import
            // Price lists of a supplier that nobody manages, imported by an operator: the world of these routes holds an
            // operator, an unmanaged supplier and (made on first use) an uploaded price list of two rows.
            RouteEntry.staff(GET, ADMIN_IMPORTS, 200, w -> {
                w.priceImport();
                return RouteRequest.of(w.importsPath() + "?page=0&size=20&sort=createdAt,desc");
            }),
            RouteEntry.staff(POST, ADMIN_IMPORTS, 201, w -> RouteRequest.of(w.importsPath(), w.importFile())),
            RouteEntry.staff(GET, ADMIN_IMPORT, 200, w -> RouteRequest.of(w.importPath())),
            RouteEntry.staff(PUT, ADMIN_IMPORT + "/mapping", 200, w -> RouteRequest.of(w.importPath() + "/mapping",
                    Map.of("headerRow", 1, "version", w.importVersion(),
                            "mapping", Map.of("title", 0, "category", 1, "packText", 2, "price", 3, "pricePer", 4)))),
            RouteEntry.staff(GET, ADMIN_IMPORT + "/rows", 200, w -> {
                w.priceImport();
                return RouteRequest.of(w.importPath() + "/rows");
            }),
            RouteEntry.staff(PATCH, ADMIN_IMPORT + "/rows/{rowId}", 200, w -> {
                UUID row = w.importRow();
                return RouteRequest.of(w.importPath() + "/rows/" + row,
                        Map.of("acknowledged", true, "version", w.importRowVersion(row)));
            }),
            RouteEntry.staff(POST, ADMIN_IMPORT + "/rows/bulk", 200, w -> {
                w.priceImport();
                return RouteRequest.of(w.importPath() + "/rows/bulk", Map.of("rowIds", w.importRowIds(), "operation", "EXCLUDE"));
            }),
            RouteEntry.staff(POST, ADMIN_IMPORT + "/publish", 200, w -> RouteRequest.of(w.importPath() + "/publish",
                    Map.of("version", w.reviewedImportVersion()))).idempotent(),
            RouteEntry.staff(DELETE, ADMIN_IMPORT, 204, w -> {
                w.priceImport();
                return RouteRequest.of(w.importPath());
            }),

            // ------------------------------------------------------------ M-03 supplier offers
            // A write that changes nothing fails the check, so the bulk routes work on an offer made for the request;
            // publishing needs a verified supplier, so the world is verified first.
            RouteEntry.organization(GET, SUPPLIER_OFFERS, Permission.SUPPLIER_DATA_READ, 200,
                    w -> {
                        w.supplierOffer();
                        return RouteRequest.of("/api/organizations/" + w.organization
                                + "/supplier/offers?page=0&size=100&sort=priceUpdatedAt,desc");
                    }),
            RouteEntry.organization(POST, SUPPLIER_OFFERS, Permission.CATALOG_MANAGE, 201,
                    w -> {
                        w.supplierProfileVersion();
                        return RouteRequest.of("/api/organizations/" + w.organization + "/supplier/offers", w.offerBody());
                    }),
            RouteEntry.organization(GET, SUPPLIER_OFFER, Permission.SUPPLIER_DATA_READ, 200,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/supplier/offers/" + w.supplierOffer())),
            RouteEntry.organization(PATCH, SUPPLIER_OFFER, Permission.CATALOG_MANAGE, 200,
                    w -> {
                        UUID offer = w.supplierOffer();
                        return RouteRequest.of("/api/organizations/" + w.organization + "/supplier/offers/" + offer,
                                Map.of("title", "Route offer " + w.organization + " " + UUID.randomUUID(),
                                        "version", w.offerVersion(offer)));
                    }),
            RouteEntry.organization(POST, SUPPLIER_OFFERS + "/publish", Permission.CATALOG_MANAGE, 200,
                    w -> {
                        w.verifySupplier();
                        return RouteRequest.of("/api/organizations/" + w.organization + "/supplier/offers/publish",
                                Map.of("offerIds", List.of(w.newSupplierOffer())));
                    }),
            RouteEntry.organization(POST, SUPPLIER_OFFERS + "/archive", Permission.CATALOG_MANAGE, 200,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/supplier/offers/archive",
                            Map.of("offerIds", List.of(w.newSupplierOffer())))),
            RouteEntry.organization(POST, SUPPLIER_OFFERS + "/confirm-actuality", Permission.CATALOG_MANAGE, 200,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/supplier/offers/confirm-actuality",
                            Map.of("offerIds", List.of(w.newSupplierOffer())))),

            // ------------------------------------------------------------ D-32 supplier products
            // A product search sees the verified products and this supplier's own: the world of these routes is a supplier organization.
            RouteEntry.organization(GET, SUPPLIER_PRODUCTS + "/search", Permission.SUPPLIER_DATA_READ, 200,
                    w -> {
                        w.supplierProfileVersion();
                        return RouteRequest.of("/api/organizations/" + w.organization + "/supplier/products/search?q=route&size=5");
                    }),
            RouteEntry.organization(POST, SUPPLIER_PRODUCTS, Permission.CATALOG_MANAGE, 201,
                    w -> {
                        w.supplierProfileVersion();
                        return RouteRequest.of("/api/organizations/" + w.organization + "/supplier/products", w.productBody());
                    }),

            // ------------------------------------------------------------ D-32 files: product pictures
            // The upload needs CATALOG_MANAGE of the organization in the path. The content of a picture is for any signed-in user:
            // the pictures of products are not secret, and the id of a file is random.
            RouteEntry.organization(POST, FILES, Permission.CATALOG_MANAGE, 201,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/files", w.productImageUpload())),
            RouteEntry.authenticated(GET, "/api/files/{fileId}/content", 200,
                    w -> RouteRequest.of("/api/files/" + w.productImage() + "/content")).sharedObject("fileId"),

            // ------------------------------------------------------------ D-32 moderation of products by an operator
            // The world of these routes holds an operator and products that a supplier made and nobody has checked.
            RouteEntry.staff(GET, ADMIN_PRODUCTS, 200, w -> {
                w.unreviewedProduct();
                return RouteRequest.of(ADMIN_PRODUCTS + "?reviewStatus=UNREVIEWED&page=0&size=20&sort=createdAt,desc");
            }),
            RouteEntry.staff(POST, ADMIN_PRODUCTS + "/{id}/verify", 200,
                    w -> RouteRequest.of(ADMIN_PRODUCTS + "/" + w.newUnreviewedProduct() + "/verify")),
            RouteEntry.staff(POST, ADMIN_PRODUCTS + "/{id}/merge", 200,
                    w -> RouteRequest.of(ADMIN_PRODUCTS + "/" + w.newUnreviewedProduct() + "/merge",
                            Map.of("intoProductId", w.catalogProduct(), "version", 0))),

            // ------------------------------------------------------------ D-42 applications, accounts, settings and the journal
            // The world of these routes holds an operator; the applications and accounts are made for the check. An organization is
            // renamed by staff whoever owns it, so its path variable is not called organizationId (that name means "the caller's").
            RouteEntry.staff(GET, ADMIN + "/applications", 200, w -> {
                w.application();
                return RouteRequest.of(ADMIN + "/applications?status=NEW&q=" + w.token() + "&page=0&size=20&sort=createdAt,desc");
            }),
            RouteEntry.staff(GET, ADMIN + "/applications/{applicationId}", 200,
                    w -> RouteRequest.of(ADMIN + "/applications/" + w.application())),
            RouteEntry.staff(POST, ADMIN + "/applications/{applicationId}/approve", 201,
                    w -> RouteRequest.of(ADMIN + "/applications/" + w.newApplication("NEW") + "/approve",
                            Map.of("email", RouteWorld.uniqueEmail(), "displayName", "Approved " + w.token(),
                                    "organizationName", "Approved org " + UUID.randomUUID(), "phone", "+77011234567", "version", 0))),
            RouteEntry.staff(POST, ADMIN + "/applications/{applicationId}/reject", 200,
                    w -> RouteRequest.of(ADMIN + "/applications/" + w.newApplication("NEW") + "/reject",
                            Map.of("reason", "not now", "version", 0))),
            RouteEntry.staff(POST, ADMIN + "/applications/{applicationId}/reopen", 200,
                    w -> RouteRequest.of(ADMIN + "/applications/" + w.newApplication("REJECTED") + "/reopen", Map.of("version", 0))),
            RouteEntry.staff(GET, ADMIN + "/accounts", 200, w -> {
                w.account();
                return RouteRequest.of(ADMIN + "/accounts?q=" + w.token() + "&page=0&size=20&sort=createdAt,desc");
            }),
            RouteEntry.staff(POST, ADMIN + "/accounts", 201, w -> RouteRequest.of(ADMIN + "/accounts",
                    Map.of("email", RouteWorld.uniqueEmail(), "displayName", "Created " + w.token(), "kind", "SUPPLIER",
                            "organizationName", "Created org " + UUID.randomUUID()))),
            RouteEntry.staff(GET, ADMIN + "/accounts/{userId}", 200, w -> RouteRequest.of(ADMIN + "/accounts/" + w.account())),
            RouteEntry.staff(PATCH, ADMIN + "/accounts/{userId}", 200, w -> {
                UUID id = w.account();
                return RouteRequest.of(ADMIN + "/accounts/" + id,
                        Map.of("displayName", "Edited " + w.token() + " " + UUID.randomUUID(), "version", w.accountVersion(id)));
            }),
            RouteEntry.staff(POST, ADMIN + "/accounts/{userId}/block", 200,
                    w -> RouteRequest.of(ADMIN + "/accounts/" + w.newAccount() + "/block", Map.of("reason", "route"))),
            RouteEntry.staff(POST, ADMIN + "/accounts/{userId}/unblock", 200,
                    w -> RouteRequest.of(ADMIN + "/accounts/" + w.blockedAccount() + "/unblock")),
            RouteEntry.staff(POST, ADMIN + "/accounts/{userId}/reset-password", 200,
                    w -> RouteRequest.of(ADMIN + "/accounts/" + w.newAccount() + "/reset-password")),
            RouteEntry.staff(PATCH, ADMIN + "/organizations/{id}", 200, w -> {
                UUID organization = w.accountOrganization();
                return RouteRequest.of(ADMIN + "/organizations/" + organization,
                        Map.of("name", "Renamed org " + UUID.randomUUID(), "version", w.accountOrganizationVersion()));
            }),
            RouteEntry.staff(GET, ADMIN + "/settings", 200, w -> RouteRequest.of(ADMIN + "/settings")),
            RouteEntry.staff(PUT, ADMIN + "/settings", 200, w -> RouteRequest.of(ADMIN + "/settings", w.flippedSettings())),
            RouteEntry.staff(GET, ADMIN + "/audit-log", 200, w -> {
                w.account();
                return RouteRequest.of(ADMIN + "/audit-log?entityType=ACCOUNT&page=0&size=20&sort=at,desc");
            }),

            // ------------------------------------------------------------ D-42 catalog: products, offers and suppliers by an operator
            // The world of these routes holds an operator and objects with the token of the world in their names; a list is asked
            // with the token, so that it holds the objects of this check and nothing of other runs.
            RouteEntry.staff(GET, ADMIN_PRODUCTS + "/{id}", 200, w -> RouteRequest.of(ADMIN_PRODUCTS + "/" + w.adminProduct())),
            RouteEntry.staff(POST, ADMIN_PRODUCTS, 201, w -> RouteRequest.of(ADMIN_PRODUCTS, w.adminProductBody())),
            RouteEntry.staff(PATCH, ADMIN_PRODUCTS + "/{id}", 200, w -> {
                UUID product = w.adminProduct();
                return RouteRequest.of(ADMIN_PRODUCTS + "/" + product,
                        Map.of("description", Map.of("ru", "Changed", "kk", "Өзгерді"), "version", w.adminProductVersion(product)));
            }),
            RouteEntry.staff(POST, ADMIN_PRODUCTS + "/{id}/image", 200,
                    w -> RouteRequest.of(ADMIN_PRODUCTS + "/" + w.adminProduct() + "/image", w.adminProductImage())),
            RouteEntry.staff(POST, ADMIN_PRODUCTS + "/{id}/archive", 200,
                    w -> RouteRequest.of(ADMIN_PRODUCTS + "/" + w.adminProduct() + "/archive")),
            RouteEntry.staff(POST, ADMIN_PRODUCTS + "/{id}/restore", 200,
                    w -> RouteRequest.of(ADMIN_PRODUCTS + "/" + w.archivedAdminProduct() + "/restore")),

            RouteEntry.staff(GET, ADMIN_SUPPLIERS, 200, w -> {
                w.adminSupplier();
                return RouteRequest.of(ADMIN_SUPPLIERS + "?q=" + w.adminToken() + "&page=0&size=20&sort=updatedAt,desc");
            }),
            RouteEntry.staff(GET, ADMIN_SUPPLIERS + "/{id}", 200, w -> RouteRequest.of(ADMIN_SUPPLIERS + "/" + w.adminSupplier())),
            RouteEntry.staff(PATCH, ADMIN_SUPPLIERS + "/{id}", 200, w -> {
                UUID supplier = w.adminSupplier();
                return RouteRequest.of(ADMIN_SUPPLIERS + "/" + supplier,
                        Map.of("legalName", "Route legal name", "version", w.adminSupplierVersion(supplier)));
            }),
            RouteEntry.staff(POST, ADMIN_SUPPLIERS + "/{id}/publish", 200,
                    w -> RouteRequest.of(ADMIN_SUPPLIERS + "/" + w.hiddenAdminSupplier() + "/publish")),
            RouteEntry.staff(POST, ADMIN_SUPPLIERS + "/{id}/hide", 200,
                    w -> RouteRequest.of(ADMIN_SUPPLIERS + "/" + w.adminSupplier() + "/hide")),

            RouteEntry.staff(GET, ADMIN_OFFERS, 200, w -> {
                w.adminOffer();
                return RouteRequest.of(ADMIN_OFFERS + "?q=" + w.adminToken() + "&page=0&size=20&sort=updatedAt,desc");
            }),
            RouteEntry.staff(GET, ADMIN_OFFERS + "/{offerId}", 200, w -> RouteRequest.of(ADMIN_OFFERS + "/" + w.adminOffer())),
            RouteEntry.staff(PATCH, ADMIN_OFFERS + "/{offerId}", 200, w -> {
                UUID offer = w.adminOffer();
                return RouteRequest.of(ADMIN_OFFERS + "/" + offer,
                        Map.of("price", Map.of("amount", "1100.00", "currency", "KZT"), "version", w.adminOfferVersion(offer)));
            }),
            RouteEntry.staff(POST, ADMIN_OFFERS + "/{offerId}/archive", 200,
                    w -> RouteRequest.of(ADMIN_OFFERS + "/" + w.adminOffer() + "/archive")),
            RouteEntry.staff(POST, ADMIN_OFFERS + "/{offerId}/publish", 200,
                    w -> RouteRequest.of(ADMIN_OFFERS + "/" + w.archivedAdminOffer() + "/publish")),

            // ------------------------------------------------------------ D-35 my suppliers and the black list of a café
            // The marks belong to the café of the path: another café reads and changes only its own (SupplierMarksApiTests). The
            // supplier in the path is a catalog object that belongs to no café, so a café reaches it by publication only.
            RouteEntry.organization(GET, SUPPLIER_MARKS, Permission.PURCHASES_READ, 200,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/supplier-marks")),
            RouteEntry.organization(PUT, SUPPLIER_MARKS + "/{supplierId}", Permission.PURCHASES_EDIT, 200,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/supplier-marks/" + w.catalogSupplier(),
                            Map.of("mark", "MINE")))
                    .sharedObject("supplierId").withoutVersion("D-35: one mark per supplier, the last write wins"),
            RouteEntry.organization(DELETE, SUPPLIER_MARKS + "/{supplierId}", Permission.PURCHASES_EDIT, 200,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/supplier-marks/" + w.markedSupplier()))
                    .sharedObject("supplierId"),

            // ------------------------------------------------------------ D-33 the cart of a branch and its checkout
            // The cart belongs to a branch of this café; the offer in the path is a catalog object that belongs to no café, so a
            // café sees it only by the rule of visibility (tested in CartApiTests). A branch of another café is 404 (CartApiTests).
            RouteEntry.organization(GET, CART, Permission.PURCHASES_READ, 200,
                    w -> {
                        w.cartLine();
                        return RouteRequest.of("/api/organizations/" + w.organization + "/cart?branchId=" + w.branch());
                    }),
            RouteEntry.organization(PUT, CART + "/lines/{offerId}", Permission.PURCHASES_EDIT, 200,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/cart/lines/" + w.catalogOffer() + "?branchId=" + w.branch(),
                            Map.of("quantity", "3")))
                    .sharedObject("offerId").withoutVersion("D-33: the last write wins, a line has no version"),
            RouteEntry.organization(DELETE, CART + "/lines/{offerId}", Permission.PURCHASES_EDIT, 200,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/cart/lines/" + w.cartLine() + "?branchId=" + w.branch()))
                    .sharedObject("offerId"),
            // D-38: the "pickup" flag of the group of a supplier; the supplier in the path is a catalog object, it has to have a line in the
            // cart of the branch of this café (else 404, tested in CartApiTests). pickup:false is always allowed, true needs the supplier's consent.
            RouteEntry.organization(PUT, CART + "/suppliers/{supplierId}/pickup", Permission.PURCHASES_EDIT, 200,
                    w -> {
                        w.cartLine();
                        return RouteRequest.of("/api/organizations/" + w.organization + "/cart/suppliers/" + w.catalogSupplier()
                                + "/pickup?branchId=" + w.branch(), Map.of("pickup", false));
                    }).sharedObject("supplierId").withoutVersion("D-38: the flag has no version, the last write wins"),
            RouteEntry.organization(DELETE, CART, Permission.PURCHASES_EDIT, 200,
                    w -> {
                        w.cartLine();
                        return RouteRequest.of("/api/organizations/" + w.organization + "/cart?branchId=" + w.branch());
                    }),
            RouteEntry.organization(POST, CART + "/checkout-preview", Permission.PURCHASES_READ, 200,
                    w -> {
                        w.cartLine();
                        return RouteRequest.of("/api/organizations/" + w.organization + "/cart/checkout-preview?branchId=" + w.branch());
                    }).readOnlyPost(),
            RouteEntry.organization(POST, CART + "/checkout", Permission.PURCHASES_EDIT, 201,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/cart/checkout?branchId=" + w.branch(),
                            w.checkoutBody())).idempotent(),

            // ------------------------------------------------------------ M-09 purchases, requests to suppliers
            // The ids of a purchase and of a sub-order are the café's own: another café reaches neither (404 through its own path).
            RouteEntry.organization(GET, PURCHASES, Permission.PURCHASES_READ, 200,
                    w -> {
                        w.purchase();
                        return RouteRequest.of("/api/organizations/" + w.organization + "/purchases?page=0&size=20&sort=createdAt,desc");
                    }),
            RouteEntry.organization(GET, PURCHASE, Permission.PURCHASES_READ, 200,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/purchases/" + w.purchase())),
            RouteEntry.organization(PUT, SUB_ORDER + "/request-text", Permission.PURCHASES_EDIT, 200,
                    w -> {
                        UUID sub = w.subOrder();
                        return RouteRequest.of("/api/organizations/" + w.organization + "/purchases/" + w.purchase() + "/sub-orders/"
                                + sub + "/request-text", Map.of("text", "Свой текст запроса " + UUID.randomUUID(),
                                "version", w.subOrderVersion(sub)));
                    }),
            RouteEntry.organization(POST, SUB_ORDER + "/request-text/reset", Permission.PURCHASES_EDIT, 200,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/purchases/" + w.purchase() + "/sub-orders/"
                            + w.subOrder() + "/request-text/reset")),
            RouteEntry.organization(POST, SUB_ORDER + "/marks", Permission.PURCHASES_EDIT, 200,
                    w -> {
                        UUID sub = w.subOrder();
                        return RouteRequest.of("/api/organizations/" + w.organization + "/purchases/" + w.purchase() + "/sub-orders/"
                                + sub + "/marks", Map.of("type", "SENT", "version", w.subOrderVersion(sub)));
                    }),
            RouteEntry.organization(POST, PURCHASE + "/repeat", Permission.PURCHASES_EDIT, 200,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/purchases/" + w.purchase() + "/repeat")),
            RouteEntry.organization(PUT, PURCHASE + "/saved", Permission.PURCHASES_EDIT, 200,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/purchases/" + w.purchase() + "/saved",
                            Map.of("title", "Корзина " + UUID.randomUUID())))
                    .withoutVersion("D-33: the title is the whole state, the last write wins"),
            RouteEntry.organization(DELETE, PURCHASE + "/saved", Permission.PURCHASES_EDIT, 200,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/purchases/" + w.savedPurchase() + "/saved")),

            // ------------------------------------------------------------ D-36 search for a supplier outside the platform
            // The request belongs to the café of the path: another café gets 404 for its id (SourcingApiTests too). The search runs on
            // the fake source of SourcingTestConfiguration. A candidate is looked up through its request and the organization, so the
            // inner id is checked as well (RouteChecks.INNER_OBJECT_CHECKED); a new candidate is made on every call, because a second
            // mark of the same channel changes nothing.
            RouteEntry.organization(POST, SOURCING, Permission.PURCHASES_EDIT, 201,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/sourcing-requests",
                            Map.of("query", "сливки 33 % 1 л", "quantity", "10 л", "note", "Нужна доставка утром"))),
            RouteEntry.organization(GET, SOURCING + "/{requestId}", Permission.PURCHASES_READ, 200,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/sourcing-requests/" + w.sourcingRequest())),
            RouteEntry.organization(POST, SOURCING + "/{requestId}/candidates/{candidateId}/contacts", Permission.PURCHASES_EDIT, 200,
                    w -> {
                        UUID[] ids = w.newSourcingCandidate();
                        return RouteRequest.of("/api/organizations/" + w.organization + "/sourcing-requests/" + ids[0] + "/candidates/"
                                + ids[1] + "/contacts", Map.of("channel", "WHATSAPP"));
                    }),

            // ------------------------------------------------------------ D-40 statistics of a supplier, the year of a cafe
            // The numbers are those of the organization of the path (SupplierDirectory#authorizeOwn); a cafe on the supplier route and a
            // supplier on the cafe route get the 404 of an object that is not there. The first read of a supplier makes its profile, so
            // the fixture reads it first and the route itself writes nothing.
            RouteEntry.organization(GET, SUPPLIER_ANALYTICS, Permission.SUPPLIER_DATA_READ, 200,
                    w -> {
                        w.supplierProfileVersion();
                        return RouteRequest.of("/api/organizations/" + w.organization + "/supplier/analytics");
                    }),
            RouteEntry.organization(GET, INSIGHTS, Permission.PURCHASES_READ, 200,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/insights")),
            RouteEntry.organization(POST, INSIGHTS + "/activity", Permission.PURCHASES_READ, 204,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/insights/activity",
                            Map.of("seconds", Map.of("CATALOG", 120, "CART", 30))))
                    .recordsOwnUsage());

    private RouteRegistry() {
    }
}
