package kz.optibuy.catalog;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.UUID;

import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

import kz.optibuy.IntegrationTestSupport;

/**
 * Rows of the catalog for the tests of the café side (M-03): products, offers and suppliers have no write API for a
 * café, so they are seeded by SQL. The database is shared by all tests, so every test makes its own category and its
 * own suppliers, and looks for them by a token nobody else uses.
 */
abstract class CatalogApiTestSupport extends IntegrationTestSupport {

    protected TestUser owner;
    protected UUID org;

    /** A café of its own with an owner who is logged in. */
    protected void startCafe(String label) throws Exception {
        owner = registerAndLogin(label);
        org = createOrganization(owner, "Cafe", "CAFE");
    }

    /** Latin letters and digits only, so that a search for it cannot hit another test's data. */
    protected static String token() {
        return "zq" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    protected static String catalogUrl(UUID organization, String tail) {
        return "/api/organizations/" + organization + "/catalog" + tail;
    }

    protected ResultActions get(String tail) throws Exception {
        return owner.client().get(catalogUrl(org, tail));
    }

    /** A branch of the café in the zone. */
    protected UUID branchInZone(UUID zone) throws Exception {
        ResultActions created = owner.client().post("/api/organizations/" + org + "/branches",
                Map.of("name", "Филиал " + token(), "address", Map.of("city", "ALMATY", "street", "ул. Абая", "building", "10"),
                        "deliveryZoneId", zone));
        created.andExpect(status().isCreated());
        return UUID.fromString(JsonPath.read(body(created), "$.id"));
    }

    protected UUID insertCategory(String nameRu, String attributeDefs) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into category (id, slug, name_ru, attribute_defs, created_at, updated_at, version) "
                + "values (?, ?, ?, cast(? as jsonb), now(), now(), 0)", id, "c-" + id, nameRu, attributeDefs);
        return id;
    }

    protected UUID insertSupplier(boolean published) {
        return insertSupplier("Поставщик " + UUID.randomUUID(), published);
    }

    protected UUID insertSupplier(String name, boolean published) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into supplier (id, name, published_at, source_kind, created_at, updated_at, version) "
                + "values (?, ?, " + (published ? "now()" : "null") + ", 'OPERATOR', now(), now(), 0)", id, name);
        return id;
    }

    /** D-35: the café marks a supplier ({@code MINE} or {@code BLOCKED}) straight in the table. */
    protected void mark(UUID organization, UUID supplier, String mark, UUID userId) {
        jdbc.update("insert into supplier_mark (organization_id, supplier_id, mark, marked_by_user_id, marked_at) "
                + "values (?, ?, ?, ?, now()) on conflict (organization_id, supplier_id) do update set mark = excluded.mark",
                organization, supplier, mark, userId);
    }

    protected UUID insertProduct(UUID categoryId, String nameRu, String baseUnit) {
        return insertProduct(categoryId, nameRu, baseUnit, "VERIFIED", null);
    }

    protected UUID insertProduct(UUID categoryId, String nameRu, String baseUnit, String reviewStatus, UUID creator) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into product (id, category_id, name_ru, base_unit, review_status, created_by_supplier_id, "
                + "created_at, updated_at, version) values (?, ?, ?, ?, ?, ?, now(), now(), 0)",
                id, categoryId, nameRu, baseUnit, reviewStatus, creator);
        return id;
    }

    /** A pack of one litre priced per pack: the simplest offer of a product counted in litres. */
    protected UUID insertLitre(UUID supplier, UUID product, String price) {
        return insertOffer(supplier, product, 1, "1", "L", price, "PACK", "PUBLISHED", null);
    }

    /**
     * An offer whose pack holds {@code innerCount} items of {@code content} {@code contentUnit} each, priced
     * {@code per} (PACK or a unit). A {@code null} price is unknown. {@code privateFor} makes it a private offer of that café.
     */
    protected UUID insertOffer(UUID supplier, UUID product, int innerCount, String content, String contentUnit, String price,
            String per, String status, UUID privateFor) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into offer (id, supplier_id, product_id, title, pack_kind, pack_inner_count, pack_content_value, "
                + "pack_content_unit, price_amount, price_currency, price_per, price_status, status, visibility, "
                + "private_for_organization_id, source_kind, created_at, updated_at, version) "
                + "values (?, ?, ?, ?, 'BOX', ?, cast(? as numeric), ?, cast(? as numeric), ?, ?, ?, ?, ?, ?, 'SUPPLIER', "
                + "now(), now(), 0)", id, supplier, product, "Предложение " + id, innerCount, content, contentUnit, price,
                price == null ? null : "KZT", per, price == null ? "UNKNOWN" : "FROM_SOURCE", status,
                privateFor == null ? "PUBLIC" : "PRIVATE", privateFor);
        return id;
    }

    /** The supplier fills in its delivery terms and names one zone (cost unknown). */
    protected void insertTerms(UUID supplier, UUID zone) {
        jdbc.update("insert into delivery_terms (supplier_id, source_kind, created_at, updated_at, version) "
                + "values (?, 'OPERATOR', now(), now(), 0)", supplier);
        jdbc.update("insert into delivery_zone_terms (id, supplier_id, zone_id) values (?, ?, ?)", UUID.randomUUID(), supplier, zone);
    }
}
