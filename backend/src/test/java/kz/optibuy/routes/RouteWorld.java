package kz.optibuy.routes;

import java.util.EnumMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.HttpMethod;

import com.jayway.jsonpath.JsonPath;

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
    private UUID cart; // M-05 carts
    private UUID disposableCart; // M-05 carts
    private UUID cartItem; // M-05 carts
    private UUID disposableCartItem; // M-05 carts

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

    /** The version a real client would have read. */
    public long branchVersion(UUID branchId) {
        Answer answer = require(owner.call(HttpMethod.GET, "/api/organizations/" + organization + "/branches", null, Csrf.VALID), 200);
        java.util.List<Number> versions = JsonPath.read(answer.body(), "$[?(@.id=='" + branchId + "')].version");
        return versions.getFirst().longValue();
    }

    // ------------------------------------------------------------ M-05 carts: a need of the café, made by its owner

    /** M-05 carts: one need of the organization, made on first use. */
    public UUID cart() {
        if (cart == null) {
            cart = createCart();
        }
        return cart;
    }

    /** M-05 carts: a need that a route may delete. */
    public UUID disposableCart() {
        if (disposableCart == null) {
            disposableCart = createCart();
        }
        return disposableCart;
    }

    /** M-05 carts: the version of a need, as a client reads it. */
    public long cartVersion(UUID cartId) {
        Answer answer = require(owner.call(HttpMethod.GET, "/api/organizations/" + organization + "/carts/" + cartId, null, Csrf.VALID), 200);
        return ((Number) JsonPath.read(answer.body(), "$.version")).longValue();
    }

    /** M-05 carts: a free item of {@link #cart()}, for a route that changes one item. */
    public UUID cartItem() {
        if (cartItem == null) {
            cartItem = addCartItem(cart());
        }
        return cartItem;
    }

    /** M-05 carts: a free item of {@link #cart()} for a route that removes it. */
    public UUID disposableCartItem() {
        if (disposableCartItem == null) {
            disposableCartItem = addCartItem(cart());
        }
        return disposableCartItem;
    }

    private UUID createCart() {
        Answer created = require(owner.call(HttpMethod.POST, "/api/organizations/" + organization + "/carts",
                Map.of("title", "Route cart " + UUID.randomUUID()), Csrf.VALID), 201);
        return UUID.fromString(JsonPath.read(created.body(), "$.id"));
    }

    private UUID addCartItem(UUID cartId) {
        Answer added = require(owner.call(HttpMethod.POST, "/api/organizations/" + organization + "/carts/" + cartId + "/items",
                Map.of("kind", "CUSTOM", "name", "Route item " + UUID.randomUUID(),
                        "quantity", Map.of("value", "2", "unit", "KG"), "cartVersion", cartVersion(cartId)), Csrf.VALID), 201);
        java.util.List<String> ids = JsonPath.read(added.body(), "$.items[-1:].id");
        return UUID.fromString(ids.getFirst());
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
    private static Answer require(Answer answer, int status) {
        if (answer.status() != status) {
            throw new IllegalStateException("Could not set up the test data: expected " + status + ", got " + answer);
        }
        return answer;
    }
}
