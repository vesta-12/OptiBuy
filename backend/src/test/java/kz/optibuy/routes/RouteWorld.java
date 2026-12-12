package kz.optibuy.routes;

import java.util.EnumMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.HttpMethod;

import com.jayway.jsonpath.JsonPath;

import kz.optibuy.ApiClient;
import kz.optibuy.identity.MembershipRole;
import kz.optibuy.routes.RouteTransport.Answer;
import kz.optibuy.routes.RouteTransport.Csrf;
import kz.optibuy.routes.RouteTransport.Session;

/**
 * Made-up users and organizations for one check, all created through the public API. A fixture points at these
 * objects, and the positive control proves it did: a 404 here means access was refused, not that the object is missing.
 */
public final class RouteWorld {

    public static final String PASSWORD = "correct horse battery staple";

    private record Person(String email, String displayName, String id) {

        Set<String> markers() {
            return Set.of(email, displayName, id);
        }
    }

    /** A member of the organization, with their session. */
    record Member(Session session, UUID membershipId) {
    }

    final RouteTransport transport;
    /** The organization under test and its OWNER. */
    public final UUID organization;
    final Session owner;
    /** A member of the organization, for a route to remove. */
    public final UUID removableMembership;
    /** Owner of another organization, with every permission there and no relation to this one. */
    final Session outsider;
    public final UUID outsiderOrganization;
    /** Registered, in no organization. */
    public final String registeredEmail;

    private UUID branch;
    private UUID disposableBranch;
    private UUID archivedBranch;

    private final Map<MembershipRole, Session> roles = new EnumMap<>(MembershipRole.class);
    private final String organizationName = "Route Org " + UUID.randomUUID();
    private final String outsiderOrganizationName = "Route Outsider Org " + UUID.randomUUID();
    private final Person ownerPerson;
    private final Person removablePerson;
    private final Person outsiderPerson;

    /** M-02 catalog: for rows that no API creates yet; {@code null} in a world that needs none. */
    private final DatabaseState database;
    private final String organizationType;
    private UUID catalogProduct;
    private UUID deliveryZone; // M-03 supplier
    private UUID catalogSupplier; // M-03 café catalog
    private UUID catalogOffer; // M-03 café catalog
    private UUID offerCategory; // M-03 offers
    private UUID supplierOffer; // M-03 offers
    private Session operator; // M-04 import
    private UUID staffSupplier; // M-04 import
    private UUID managedSupplier; // M-04 import
    private UUID priceImport; // M-04 import
    private final String importToken = UUID.randomUUID().toString().substring(0, 8); // M-04 import
    private UUID purchase; // M-09 purchases
    private UUID subOrder; // M-09 purchases
    private UUID productImage; // D-32 files
    private UUID unreviewedProduct; // D-32 moderation
    private UUID sourcingRequest; // D-36 sourcing

    public RouteWorld(RouteTransport transport) {
        this(transport, null);
    }

    public RouteWorld(RouteTransport transport, DatabaseState database) {
        this(transport, database, "CAFE");
    }

    /** M-03 supplier: {@code organizationType} is the type of the organization under test and of the outsider's. */
    public RouteWorld(RouteTransport transport, DatabaseState database, String organizationType) {
        this.organizationType = organizationType;
        this.transport = transport;
        this.database = database;
        ownerPerson = register();
        owner = logIn(ownerPerson.email());
        organization = createOrganization(owner, organizationName, organizationType);
        roles.put(MembershipRole.OWNER, owner);
        removablePerson = register();
        removableMembership = addMember(removablePerson.email(), MembershipRole.MEMBER);
        outsiderPerson = register();
        outsider = logIn(outsiderPerson.email());
        outsiderOrganization = createOrganization(outsider, outsiderOrganizationName, organizationType);
        registeredEmail = register().email();
    }

    public static String uniqueEmail() {
        return "route-" + UUID.randomUUID() + "@example.com";
    }

    Session anonymous() {
        return transport.newSession();
    }

    /** Someone who has this role in the organization under test. */
    Session withRole(MembershipRole role) {
        return roles.computeIfAbsent(role, wanted -> newMember(wanted).session());
    }

    Member newMember(MembershipRole role) {
        String email = register().email();
        UUID membership = addMember(email, role);
        return new Member(logIn(email), membership);
    }

    void remove(Member member) {
        require(owner.call(HttpMethod.DELETE, "/api/organizations/" + organization + "/members/" + member.membershipId(), null, Csrf.VALID), 204);
    }

    /**
     * What an outsider must not see. These are only what is unique to this world: a number of members or anything
     * derived from them cannot be searched for like this.
     */
    Set<String> victimMarkers() {
        Set<String> markers = new HashSet<>(victimNames());
        markers.add(organization.toString());
        markers.add(removableMembership.toString());
        return markers;
    }

    /** The same, for an answer that echoes the path it was asked about: everything but the ids in the path. */
    Set<String> victimNames() {
        Set<String> markers = new HashSet<>(Set.of(organizationName));
        markers.addAll(ownerPerson.markers());
        markers.addAll(removablePerson.markers());
        return markers;
    }

    /** What a member of the organization under test must not see. */
    Set<String> outsiderMarkers() {
        Set<String> markers = new HashSet<>(Set.of(outsiderOrganization.toString(), outsiderOrganizationName));
        markers.addAll(outsiderPerson.markers());
        return markers;
    }

    /** The version a real client would have read. Asked each time, so that a fixture never holds a stale one. */
    public long organizationVersion() {
        Answer answer = require(owner.call(HttpMethod.GET, "/api/organizations/" + organization, null, Csrf.VALID), 200);
        return ((Number) JsonPath.read(answer.body(), "$.version")).longValue();
    }

    /** The first branch of the organization, so its default one. Made on first use: most routes do not need it. */
    public UUID branch() {
        if (branch == null) {
            branch = createBranch("Route Branch " + UUID.randomUUID());
        }
        return branch;
    }

    /** An active branch that is not the default one, for a route that archives. */
    public UUID disposableBranch() {
        if (disposableBranch == null) {
            branch();
            disposableBranch = createBranch("Route Disposable Branch " + UUID.randomUUID());
        }
        return disposableBranch;
    }

    /** An archived branch, for a route that restores. */
    public UUID archivedBranch() {
        if (archivedBranch == null) {
            branch();
            archivedBranch = createBranch("Route Archived Branch " + UUID.randomUUID());
            require(owner.call(HttpMethod.POST, "/api/organizations/" + organization + "/branches/" + archivedBranch + "/archive",
                    null, Csrf.VALID), 200);
        }
        return archivedBranch;
    }

    /**
     * M-02 catalog: a verified product of the common catalog. It belongs to no organization, so it is made by SQL, once
     * per world, with a category of its own.
     */
    public UUID catalogProduct() {
        if (catalogProduct == null) {
            if (database == null) {
                throw new IllegalStateException("This world has no database access: use RouteWorld(transport, database)");
            }
            UUID category = UUID.randomUUID();
            database.jdbc().update("insert into category (id, slug, name_ru, created_at, updated_at, version) "
                    + "values (?, ?, ?, now(), now(), 0)", category, "route-" + category, "Route category " + category);
            catalogProduct = UUID.randomUUID();
            database.jdbc().update("insert into product (id, category_id, name_ru, base_unit, created_at, updated_at, version) "
                    + "values (?, ?, ?, 'L', now(), now(), 0)", catalogProduct, category, "Route product " + catalogProduct);
        }
        return catalogProduct;
    }

    /** M-03 café catalog: a supplier whose profile is published, made by SQL once per world. */
    public UUID catalogSupplier() {
        if (catalogSupplier == null) {
            requireDatabase();
            catalogSupplier = UUID.randomUUID();
            database.jdbc().update("insert into supplier (id, name, published_at, source_kind, created_at, updated_at, version) "
                    + "values (?, ?, now(), 'OPERATOR', now(), now(), 0)", catalogSupplier, "Route supplier " + catalogSupplier);
        }
        return catalogSupplier;
    }

    /** M-03 café catalog: a public offer of {@link #catalogSupplier()} for {@link #catalogProduct()}. */
    public UUID catalogOffer() {
        if (catalogOffer == null) {
            UUID supplier = catalogSupplier();
            UUID product = catalogProduct();
            catalogOffer = UUID.randomUUID();
            database.jdbc().update("insert into offer (id, supplier_id, product_id, title, pack_kind, pack_inner_count, "
                    + "pack_content_value, pack_content_unit, price_amount, price_currency, price_per, price_status, status, "
                    + "visibility, source_kind, created_at, updated_at, version) values (?, ?, ?, 'Route offer', 'BOX', 1, 1, 'L', "
                    + "1000, 'KZT', 'PACK', 'FROM_SOURCE', 'PUBLISHED', 'PUBLIC', 'SUPPLIER', now(), now(), 0)",
                    catalogOffer, supplier, product);
        }
        return catalogOffer;
    }

    private void requireDatabase() {
        if (database == null) {
            throw new IllegalStateException("This world has no database access: use RouteWorld(transport, database)");
        }
    }

    /**
     * M-03 supplier: the version of the profile, as a client reads it. The first read makes the profile, so a fixture
     * that calls this first keeps the read of the route itself from writing.
     */
    public long supplierProfileVersion() {
        Answer answer = require(owner.call(HttpMethod.GET, "/api/organizations/" + organization + "/supplier/profile", null, Csrf.VALID), 200);
        return ((Number) JsonPath.read(answer.body(), "$.version")).longValue();
    }

    /** M-03 supplier: the version of the delivery terms, as a client reads it; also makes the profile. */
    public long deliveryTermsVersion() {
        Answer answer = require(owner.call(HttpMethod.GET, "/api/organizations/" + organization + "/supplier/delivery-terms", null, Csrf.VALID), 200);
        return ((Number) JsonPath.read(answer.body(), "$.version")).longValue();
    }

    /** M-03 supplier: a delivery zone of the dictionary, which has no write API; made once per world. */
    public UUID deliveryZone() {
        if (database == null) {
            throw new IllegalStateException("This world has no database access: use RouteWorld(transport, database)");
        }
        if (deliveryZone == null) {
            deliveryZone = UUID.randomUUID();
            database.jdbc().update("insert into delivery_zone (id, city, name_ru, archived, created_at, updated_at, version) "
                    + "values (?, 'ALMATY', ?, false, now(), now(), 0)", deliveryZone, "Route zone " + deliveryZone);
        }
        return deliveryZone;
    }

    /** M-03 offers: a category of the dictionary, which has no write API; made once per world. */
    private UUID offerCategory() {
        if (database == null) {
            throw new IllegalStateException("This world has no database access: use RouteWorld(transport, database)");
        }
        if (offerCategory == null) {
            offerCategory = UUID.randomUUID();
            database.jdbc().update("insert into category (id, slug, name_ru, created_at, updated_at, version) "
                    + "values (?, ?, ?, now(), now(), 0)", offerCategory, "route-offer-" + offerCategory,
                    "Route offer category " + offerCategory);
        }
        return offerCategory;
    }

    /** M-03 offers: a valid {@code OfferInput}; the title holds the id of the organization, so its list can be told from another's. */
    public Map<String, Object> offerBody() {
        return Map.of("title", "Route offer " + organization + " " + UUID.randomUUID(), "categoryId", offerCategory(),
                "pack", Map.of("kind", "CRATE", "innerCount", 12, "content", Map.of("value", "1", "unit", "L")),
                "price", Map.of("amount", Map.of("amount", "9600.00", "currency", "KZT"), "per", "PACK"),
                "availability", "CONFIRMED");
    }

    /** M-03 offers: a new draft offer of the supplier, with a known price and availability and a category. */
    public UUID newSupplierOffer() {
        supplierProfileVersion();
        Answer created = require(owner.call(HttpMethod.POST, "/api/organizations/" + organization + "/supplier/offers",
                offerBody(), Csrf.VALID), 201);
        return UUID.fromString(JsonPath.read(created.body(), "$.id"));
    }

    /** M-03 offers: one offer for the routes that read or change a single one; made on first use. */
    public UUID supplierOffer() {
        if (supplierOffer == null) {
            supplierOffer = newSupplierOffer();
        }
        return supplierOffer;
    }

    /** M-03 offers: the version of an offer, as a client reads it. */
    public long offerVersion(UUID offerId) {
        Answer answer = require(owner.call(HttpMethod.GET, "/api/organizations/" + organization + "/supplier/offers/" + offerId,
                null, Csrf.VALID), 200);
        return ((Number) JsonPath.read(answer.body(), "$.version")).longValue();
    }

    /** M-03 offers: the supplier is verified (the operator's step, which has no API yet), so that it can publish. */
    public void verifySupplier() {
        supplierProfileVersion();
        database.jdbc().update("update supplier set verification_status = 'VERIFIED', published_at = now() "
                + "where organization_id = ?", organization);
    }

    // ------------------------------------------------------------------------------------------------- M-04 import

    /** M-04: an operator, who has a service role and no organization. Made on first use: the grant is by SQL (D-27). */
    public Session operator() {
        if (operator == null) {
            requireDatabase();
            Person person = register();
            database.jdbc().update("insert into staff_member (user_id, role, created_at) values (?::uuid, 'OPERATOR', now())", person.id());
            operator = logIn(person.email());
        }
        return operator;
    }

    /** M-04: a supplier profile that nobody manages (made by an operator), once per world. */
    public UUID staffSupplier() {
        if (staffSupplier == null) {
            requireDatabase();
            staffSupplier = UUID.randomUUID();
            database.jdbc().update("insert into supplier (id, name, published_at, source_kind, created_at, updated_at, version) "
                    + "values (?, ?, now(), 'OPERATOR', now(), now(), 0)", staffSupplier, "Route unmanaged supplier " + staffSupplier);
        }
        return staffSupplier;
    }

    /** M-04: a supplier profile that has an organization of its own, so the operator's paths do not open it. */
    public UUID managedSupplier() {
        if (managedSupplier == null) {
            requireDatabase();
            managedSupplier = UUID.randomUUID();
            database.jdbc().update("insert into supplier (id, organization_id, name, source_kind, created_at, updated_at, version) "
                    + "values (?, ?, ?, 'SUPPLIER', now(), now(), 0)", managedSupplier, organization, "Route managed supplier " + managedSupplier);
        }
        return managedSupplier;
    }

    /** What a list of this world's imports must hold, so that finding nothing foreign in it proves something. */
    Set<String> staffMarkers() {
        return Set.of(importToken);
    }

    public String importsPath() {
        return "/api/admin/suppliers/" + staffSupplier() + "/price-imports";
    }

    /** M-04: a price list of two rows: a good one, and one without a price. */
    public ApiClient.FilePart importFile() {
        String category = offerCategoryName();
        String text = "Наименование;Категория;Фасовка;Цена;За\n"
                + "Route import " + importToken + " A;" + category + ";12х1 л;9600;упаковка\n"
                + "Route import " + importToken + " B;" + category + ";1 кг;;упаковка\n";
        return new ApiClient.FilePart("file", "route-" + importToken + ".csv", "text/csv",
                text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /** M-04: an uploaded and parsed price list, once per world. */
    public UUID priceImport() {
        if (priceImport == null) {
            Answer created = require(operator().call(HttpMethod.POST, importsPath(), importFile(), Csrf.VALID), 201);
            priceImport = UUID.fromString(JsonPath.read(created.body(), "$.id"));
        }
        return priceImport;
    }

    public String importPath() {
        return importsPath() + "/" + priceImport();
    }

    public long importVersion() {
        Answer answer = require(operator().call(HttpMethod.GET, importPath(), null, Csrf.VALID), 200);
        return ((Number) JsonPath.read(answer.body(), "$.version")).longValue();
    }

    /** M-04: the row without a price, which is an error until a person accepts it. */
    public UUID importRow() {
        Answer rows = require(operator().call(HttpMethod.GET, importPath() + "/rows?status=ERROR", null, Csrf.VALID), 200);
        java.util.List<String> ids = JsonPath.read(rows.body(), "$.items[*].id");
        return UUID.fromString(ids.getFirst());
    }

    public long importRowVersion(UUID rowId) {
        Answer rows = require(operator().call(HttpMethod.GET, importPath() + "/rows", null, Csrf.VALID), 200);
        java.util.List<Number> versions = JsonPath.read(rows.body(), "$.items[?(@.id=='" + rowId + "')].version");
        return versions.getFirst().longValue();
    }

    /** M-04: every row of the import, so that a bulk call has something to change. */
    public java.util.List<UUID> importRowIds() {
        Answer rows = require(operator().call(HttpMethod.GET, importPath() + "/rows", null, Csrf.VALID), 200);
        java.util.List<String> ids = JsonPath.read(rows.body(), "$.items[*].id");
        return ids.stream().map(UUID::fromString).toList();
    }

    /** M-04: the price list is reviewed: what is only a warning is acknowledged, so that publication has something to write. */
    public long reviewedImportVersion() {
        priceImport();
        require(operator().call(HttpMethod.POST, importPath() + "/rows/bulk",
                Map.of("rowIds", importRowIds(), "operation", "ACKNOWLEDGE"), Csrf.VALID), 200);
        return importVersion();
    }

    private String offerCategoryName() {
        offerCategory();
        return database.jdbc().queryForObject("select name_ru from category where id = ?", String.class, offerCategory);
    }

    /** The version a real client would have read. */
    public long branchVersion(UUID branchId) {
        Answer answer = require(owner.call(HttpMethod.GET, "/api/organizations/" + organization + "/branches", null, Csrf.VALID), 200);
        java.util.List<Number> versions = JsonPath.read(answer.body(), "$[?(@.id=='" + branchId + "')].version");
        return versions.getFirst().longValue();
    }

    // ------------------------------------------------------------ D-33 cart, checkout, purchases

    private String cartUrl() {
        return "/api/organizations/" + organization + "/cart";
    }

    /** D-33: a line of the active cart of {@link #branch()}: the offer of {@link #catalogOffer()}, 2 packs. Put again on every call. */
    public UUID cartLine() {
        UUID offer = catalogOffer();
        require(owner.call(HttpMethod.PUT, cartUrl() + "/lines/" + offer + "?branchId=" + branch(), Map.of("quantity", "2"), Csrf.VALID), 200);
        return offer;
    }

    /** D-35: {@link #catalogSupplier()} is in "my suppliers" of the organization. Put again on every call. */
    public UUID markedSupplier() {
        UUID supplier = catalogSupplier();
        require(owner.call(HttpMethod.PUT, "/api/organizations/" + organization + "/supplier-marks/" + supplier, Map.of("mark", "MINE"), Csrf.VALID), 200);
        return supplier;
    }

    /** D-33: the body of a checkout of the cart of {@link #branch()}: the plan as in the cart and the fingerprint of a fresh preview. */
    public Map<String, Object> checkoutBody() {
        cartLine();
        Answer preview = require(owner.call(HttpMethod.POST, cartUrl() + "/checkout-preview?branchId=" + branch(), null, Csrf.VALID), 200);
        return Map.of("plan", "AS_IS", "fingerprint", JsonPath.<String>read(preview.body(), "$.fingerprint"),
                "desiredDeliveryDate", "2099-01-01");
    }

    /** M-09: a purchase of the organization, made on first use. */
    public UUID purchase() {
        if (purchase == null) {
            Answer made = require(owner.call(HttpMethod.POST, cartUrl() + "/checkout?branchId=" + branch(), checkoutBody(), Csrf.VALID,
                    Map.of("Idempotency-Key", UUID.randomUUID().toString())), 201);
            purchase = UUID.fromString(JsonPath.read(made.body(), "$.id"));
            subOrder = UUID.fromString(JsonPath.read(made.body(), "$.subOrders[0].id"));
        }
        return purchase;
    }

    /** D-33: a purchase that is kept under a title. */
    public UUID savedPurchase() {
        UUID id = purchase();
        require(owner.call(HttpMethod.PUT, "/api/organizations/" + organization + "/purchases/" + id + "/saved",
                Map.of("title", "Route saved " + importToken), Csrf.VALID), 200);
        return id;
    }

    /** M-09: the first sub-order of {@link #purchase()}. */
    public UUID subOrder() {
        purchase();
        return subOrder;
    }

    /** M-09: the version of a sub-order, as a client reads it. */
    public long subOrderVersion(UUID subOrderId) {
        Answer answer = require(owner.call(HttpMethod.GET, "/api/organizations/" + organization + "/purchases/" + purchase(), null,
                Csrf.VALID), 200);
        java.util.List<Number> versions = JsonPath.read(answer.body(), "$.subOrders[?(@.id=='" + subOrderId + "')].version");
        return versions.getFirst().longValue();
    }

    private UUID createBranch(String name) {
        Answer created = require(owner.call(HttpMethod.POST, "/api/organizations/" + organization + "/branches",
                Map.of("name", name, "address", Map.of("city", "ALMATY", "street", "ул. Проверки", "building", "1")),
                Csrf.VALID), 201);
        return UUID.fromString(JsonPath.read(created.body(), "$.id"));
    }

    private Person register() {
        String email = uniqueEmail();
        String name = "Route Person " + UUID.randomUUID();
        Answer registered = require(transport.newSession().call(HttpMethod.POST, "/api/auth/register",
                Map.of("email", email, "password", PASSWORD, "displayName", name), Csrf.VALID), 201);
        return new Person(email, name, JsonPath.read(registered.body(), "$.id"));
    }

    private Session logIn(String email) {
        Session session = transport.newSession();
        require(session.call(HttpMethod.POST, "/api/auth/login", Map.of("email", email, "password", PASSWORD), Csrf.VALID), 200);
        return session;
    }

    private UUID createOrganization(Session creator, String name, String type) {
        Answer created = require(creator.call(HttpMethod.POST, "/api/organizations", Map.of("name", name, "type", type), Csrf.VALID), 201);
        return UUID.fromString(JsonPath.read(created.body(), "$.id"));
    }

    private UUID addMember(String email, MembershipRole role) {
        Answer added = require(owner.call(HttpMethod.POST, "/api/organizations/" + organization + "/members",
                Map.of("email", email, "role", role.name()), Csrf.VALID), 201);
        return UUID.fromString(JsonPath.read(added.body(), "$.membershipId"));
    }

    /** A world that cannot be set up must stop the check, not turn into a false result. */
    // ------------------------------------------------------------------------------------------------- D-32 files and moderation

    /** A real PNG of one pixel; what matters to the server is its first bytes. */
    public static final byte[] PNG = java.util.Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==");

    /** D-32: the upload of a product picture, as a form. */
    public ApiClient.FilePart productImageUpload() {
        return new ApiClient.FilePart("file", "route-" + importToken + ".png", "image/png", PNG, Map.of("purpose", "PRODUCT_IMAGE"));
    }

    /** D-32: a product picture uploaded by the owner of this organization, once per world; its id. */
    public UUID productImage() {
        if (productImage == null) {
            Answer created = require(owner.call(HttpMethod.POST, "/api/organizations/" + organization + "/files",
                    productImageUpload(), Csrf.VALID), 201);
            productImage = UUID.fromString(JsonPath.read(created.body(), "$.id"));
        }
        return productImage;
    }

    /** D-32: a valid {@code SupplierProductInput}; the name holds the token of the world, so its list can be told from another's. */
    public Map<String, Object> productBody() {
        return Map.of("categoryId", offerCategory(), "name", Map.of("ru", "Route product " + importToken + " " + UUID.randomUUID()),
                "unbranded", true, "baseUnit", "KG", "imageFileId", productImage());
    }

    /**
     * D-32: a product that a supplier made and no operator has checked, by SQL: a new one every call. Its name holds the token of the
     * world, so that the operator's list is known to hold the objects of this check.
     */
    public UUID newUnreviewedProduct() {
        requireDatabase();
        UUID category = UUID.randomUUID();
        database.jdbc().update("insert into category (id, slug, name_ru, created_at, updated_at, version) "
                + "values (?, ?, ?, now(), now(), 0)", category, "route-" + category, "Route category " + category);
        UUID product = UUID.randomUUID();
        database.jdbc().update("insert into product (id, category_id, name_ru, base_unit, review_status, created_by_supplier_id, "
                + "created_at, updated_at, version) values (?, ?, ?, 'L', 'UNREVIEWED', ?, now(), now(), 0)",
                product, category, "Route unreviewed " + importToken + " " + product, catalogSupplier());
        return product;
    }

    /** D-32: one unreviewed product for the routes that read the queue; made on first use. */
    public UUID unreviewedProduct() {
        if (unreviewedProduct == null) {
            unreviewedProduct = newUnreviewedProduct();
        }
        return unreviewedProduct;
    }

    // ------------------------------------------------------------ D-42 catalog: products, offers and suppliers by an operator

    private UUID adminCategory;
    private UUID adminProduct;
    private UUID adminSupplier;
    private UUID adminOffer;

    /** D-42: a category of this world, by SQL, once. */
    public UUID adminCategory() {
        if (adminCategory == null) {
            requireDatabase();
            adminCategory = UUID.randomUUID();
            database.jdbc().update("insert into category (id, slug, name_ru, created_at, updated_at, version) "
                    + "values (?, ?, ?, now(), now(), 0)", adminCategory, "route-" + adminCategory, "Route admin category " + adminCategory);
        }
        return adminCategory;
    }

    private UUID newAdminProduct(boolean archived) {
        requireDatabase();
        UUID product = UUID.randomUUID();
        database.jdbc().update("insert into product (id, category_id, name_ru, base_unit, review_status, archived, created_at, updated_at, version) "
                + "values (?, ?, ?, 'L', 'VERIFIED', ?, now(), now(), 0)", product, adminCategory(),
                "Route admin product " + importToken + " " + product, archived);
        return product;
    }

    /** D-42: a verified product with the token of the world in its name; once per world. */
    public UUID adminProduct() {
        if (adminProduct == null) {
            adminProduct = newAdminProduct(false);
        }
        return adminProduct;
    }

    /** D-42: an archived product, for the route that restores it. */
    public UUID archivedAdminProduct() {
        return newAdminProduct(true);
    }

    /** D-42: the version of a product as an operator reads it. */
    public long adminProductVersion(UUID product) {
        Answer answer = require(operator().call(HttpMethod.GET, "/api/admin/products/" + product, null, Csrf.VALID), 200);
        return ((Number) JsonPath.read(answer.body(), "$.version")).longValue();
    }

    /** D-42: a valid body for the creation of a product: a name of its own, no brand by design. */
    public Map<String, Object> adminProductBody() {
        java.util.LinkedHashMap<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("name", Map.of("ru", "Route created product " + importToken + " " + UUID.randomUUID()));
        body.put("categoryId", adminCategory());
        body.put("brand", null);
        body.put("baseUnit", "KG");
        return body;
    }

    /** D-42: the picture of a product, as a form. */
    public ApiClient.FilePart adminProductImage() {
        return new ApiClient.FilePart("file", "route-" + importToken + ".png", "image/png", PNG);
    }

    private UUID newAdminSupplier(boolean published) {
        requireDatabase();
        UUID supplier = UUID.randomUUID();
        database.jdbc().update("insert into supplier (id, name, verification_status, published_at, source_kind, created_at, updated_at, version) "
                + "values (?, ?, ?, ?, 'OPERATOR', now(), now(), 0)", supplier, "Route admin supplier " + importToken + " " + supplier,
                published ? "VERIFIED" : "UNVERIFIED", published ? new java.sql.Timestamp(System.currentTimeMillis()) : null);
        return supplier;
    }

    /** D-42: a published supplier with the token of the world in its name; once per world. */
    public UUID adminSupplier() {
        if (adminSupplier == null) {
            adminSupplier = newAdminSupplier(true);
        }
        return adminSupplier;
    }

    /** D-42: a supplier that is not published, for the route that publishes it. */
    public UUID hiddenAdminSupplier() {
        return newAdminSupplier(false);
    }

    /** D-42: the version of a supplier as an operator reads it. */
    public long adminSupplierVersion(UUID supplier) {
        Answer answer = require(operator().call(HttpMethod.GET, "/api/admin/suppliers/" + supplier, null, Csrf.VALID), 200);
        return ((Number) JsonPath.read(answer.body(), "$.version")).longValue();
    }

    private UUID newAdminOffer(String status) {
        requireDatabase();
        UUID offer = UUID.randomUUID();
        database.jdbc().update("insert into offer (id, supplier_id, product_id, title, pack_kind, pack_inner_count, pack_content_value, "
                + "pack_content_unit, price_amount, price_currency, price_per, price_status, price_updated_at, availability, status, "
                + "visibility, source_kind, created_at, updated_at, version) values (?, ?, ?, ?, 'BOX', 1, 1, 'L', 1000, 'KZT', 'PACK', "
                + "'CONFIRMED_BY_SUPPLIER', now(), 'CONFIRMED', ?, 'PUBLIC', 'SUPPLIER', now(), now(), 0)",
                offer, adminSupplier(), adminProduct(), "Route admin offer " + importToken + " " + offer, status);
        return offer;
    }

    /** D-42: a published public offer with the token of the world in its title; once per world. */
    public UUID adminOffer() {
        if (adminOffer == null) {
            adminOffer = newAdminOffer("PUBLISHED");
        }
        return adminOffer;
    }

    /** D-42: an archived offer, for the route that publishes it. */
    public UUID archivedAdminOffer() {
        return newAdminOffer("ARCHIVED");
    }

    /** D-42: the version of an offer as an operator reads it. */
    public long adminOfferVersion(UUID offer) {
        Answer answer = require(operator().call(HttpMethod.GET, "/api/admin/offers/" + offer, null, Csrf.VALID), 200);
        return ((Number) JsonPath.read(answer.body(), "$.version")).longValue();
    }

    /** What the lists of the D-42 admin routes must hold, so that finding nothing foreign in them proves something. */
    public String adminToken() {
        return importToken;
    }

    // ------------------------------------------------------------ D-36 search for a supplier outside the platform

    private String sourcingUrl() {
        return "/api/organizations/" + organization + "/sourcing-requests";
    }

    /** D-36: a new search request of the organization, made through the API with the fake source; returns its id and the first candidate. */
    public UUID[] newSourcingCandidate() {
        Answer made = require(owner.call(HttpMethod.POST, sourcingUrl(), Map.of("query", "сливки 33 % 1 л"), Csrf.VALID), 201);
        return new UUID[] {UUID.fromString(JsonPath.read(made.body(), "$.id")), UUID.fromString(JsonPath.read(made.body(), "$.candidates[0].id"))};
    }

    /** D-36: one search request for the routes that read it; made on first use. */
    public UUID sourcingRequest() {
        if (sourcingRequest == null) {
            sourcingRequest = newSourcingCandidate()[0];
        }
        return sourcingRequest;
    }

    // ------------------------------------------------------------ D-42 applications, accounts and settings of the admin panel

    private UUID adminApplication;
    private UUID adminAccount;

    /** D-42: an application with the given status, made by SQL (the form of the landing is public and has its own route entry). */
    public UUID newApplication(String status) {
        requireDatabase();
        UUID id = UUID.randomUUID();
        database.jdbc().update("insert into registration_application (id, phone, email, organization_name, client_type, status, "
                + "rejection_reason, created_at, handled_at, version) values (?, '+77011234567', ?, ?, 'CAFE', ?, ?, now(), "
                + ("NEW".equals(status) ? "null" : "now()") + ", 0)", id, uniqueEmail(),
                "Route app " + importToken + " " + id, status, "REJECTED".equals(status) ? "no reason" : null);
        return id;
    }

    /** D-42: one application for the routes that read it; made on first use. */
    public UUID application() {
        if (adminApplication == null) {
            adminApplication = newApplication("NEW");
        }
        return adminApplication;
    }

    /** D-42: a client account made by the operator through the API; its name holds the token of this world. */
    public UUID newAccount() {
        Answer made = require(operator().call(HttpMethod.POST, "/api/admin/accounts", Map.of("email", uniqueEmail(),
                "displayName", "Route account " + importToken + " " + UUID.randomUUID(), "kind", "CAFE",
                "organizationName", "Route account org " + UUID.randomUUID()), Csrf.VALID), 201);
        return UUID.fromString(JsonPath.read(made.body(), "$.account.id"));
    }

    /** D-42: one account for the routes that read or change it; made on first use. */
    public UUID account() {
        if (adminAccount == null) {
            adminAccount = newAccount();
        }
        return adminAccount;
    }

    public long accountVersion(UUID userId) {
        Answer answer = require(operator().call(HttpMethod.GET, "/api/admin/accounts/" + userId, null, Csrf.VALID), 200);
        return ((Number) JsonPath.read(answer.body(), "$.version")).longValue();
    }

    /** D-42: the account is blocked, so that unblocking it changes something. */
    public UUID blockedAccount() {
        UUID id = newAccount();
        require(operator().call(HttpMethod.POST, "/api/admin/accounts/" + id + "/block", Map.of("reason", "route"), Csrf.VALID), 200);
        return id;
    }

    /** D-42: the organization of {@link #account()} and its version. */
    public UUID accountOrganization() {
        Answer answer = require(operator().call(HttpMethod.GET, "/api/admin/accounts/" + account(), null, Csrf.VALID), 200);
        return UUID.fromString(JsonPath.read(answer.body(), "$.organizations[0].id"));
    }

    public long accountOrganizationVersion() {
        Answer answer = require(operator().call(HttpMethod.GET, "/api/admin/accounts/" + account(), null, Csrf.VALID), 200);
        return ((Number) JsonPath.read(answer.body(), "$.organizations[0].version")).longValue();
    }

    /**
     * D-42: the settings are one row for the whole platform, so a check must change them visibly: the row is set to
     * "hidden" by SQL and the request turns the demo data back on (the default). A refused request does not: the test classes restore it.
     */
    public Map<String, Object> flippedSettings() {
        requireDatabase();
        database.jdbc().update("update platform_setting set show_demo_data = false, version = version + 1 where id = 1");
        Answer answer = require(operator().call(HttpMethod.GET, "/api/admin/settings", null, Csrf.VALID), 200);
        return Map.of("showDemoData", true, "version", ((Number) JsonPath.read(answer.body(), "$.version")).longValue());
    }

    public String token() {
        return importToken;
    }

    private static Answer require(Answer answer, int status) {
        if (answer.status() != status) {
            throw new IllegalStateException("Could not set up the test data: expected " + status + ", got " + answer);
        }
        return answer;
    }
}
