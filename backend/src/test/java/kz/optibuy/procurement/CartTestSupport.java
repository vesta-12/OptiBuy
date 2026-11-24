package kz.optibuy.procurement;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

import kz.optibuy.IntegrationTestSupport;

/**
 * A café with a branch in a delivery zone, and the rows of the catalog that the cart needs (suppliers, products, offers,
 * delivery terms), seeded by SQL: the catalog has no write API for a café. The database is shared by all tests, so every test
 * makes its own café, category, suppliers and products.
 */
public abstract class CartTestSupport extends IntegrationTestSupport {

    protected static final String FAR = "2099-01-01";

    protected TestUser owner;
    protected UUID org;
    protected UUID zone;
    protected UUID branch;
    protected UUID category;

    @BeforeEach
    void setUpCafe() throws Exception {
        owner = registerAndLogin("cart-owner");
        org = createOrganization(owner, "Cafe", "CAFE");
        zone = insertDeliveryZone("Зона " + UUID.randomUUID(), null, false);
        branch = branchIn(owner, org, "Филиал", zone);
        category = insertCategory(null, "c-" + UUID.randomUUID(), "Категория " + UUID.randomUUID(), null, 0, "[]", false);
    }

    protected UUID branchIn(TestUser user, UUID organization, String name, UUID deliveryZone) throws Exception {
        ResultActions created = user.client().post("/api/organizations/" + organization + "/branches",
                Map.of("name", name, "address", Map.of("city", "ALMATY", "street", "ул. Абая", "building", "10"),
                        "deliveryZoneId", deliveryZone));
        created.andExpect(status().isCreated());
        return UUID.fromString(JsonPath.read(body(created), "$.id"));
    }

    // ------------------------------------------------------------------------------------------------ the API

    protected String cartUrl(UUID organization, UUID branchId) {
        return "/api/organizations/" + organization + "/cart?branchId=" + branchId;
    }

    protected String lineUrl(UUID organization, UUID branchId, UUID offer) {
        return "/api/organizations/" + organization + "/cart/lines/" + offer + "?branchId=" + branchId;
    }

    protected ResultActions getCart() throws Exception {
        return owner.client().get(cartUrl(org, branch));
    }

    protected ResultActions put(UUID offer, String quantity) throws Exception {
        return owner.client().send(HttpMethod.PUT, lineUrl(org, branch, offer), Map.of("quantity", quantity));
    }

    protected ResultActions preview() throws Exception {
        return owner.client().post("/api/organizations/" + org + "/cart/checkout-preview?branchId=" + branch, null);
    }

    protected ResultActions previewWith(boolean alternatives, boolean overbuy, String date) throws Exception {
        return owner.client().post("/api/organizations/" + org + "/cart/checkout-preview?branchId=" + branch, options(alternatives, overbuy, date));
    }

    protected static Map<String, Object> options(boolean alternatives, boolean overbuy, String date) {
        Map<String, Object> options = new LinkedHashMap<>();
        options.put("allowAlternatives", alternatives);
        options.put("allowOverbuy", overbuy);
        options.put("desiredDeliveryDate", date);
        return options;
    }

    protected ResultActions put(UUID offer, String quantity, boolean locked) throws Exception {
        return owner.client().send(HttpMethod.PUT, lineUrl(org, branch, offer), Map.of("quantity", quantity, "locked", locked));
    }

    protected ResultActions checkoutWith(String plan, Map<String, Object> options, String fingerprint, String date) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("plan", plan);
        body.put("options", options);
        body.put("fingerprint", fingerprint);
        body.put("desiredDeliveryDate", date);
        return owner.client().withHeader("Idempotency-Key", UUID.randomUUID().toString())
                .post("/api/organizations/" + org + "/cart/checkout?branchId=" + branch, body);
    }

    protected String fingerprint() throws Exception {
        return JsonPath.read(body(preview().andExpect(status().isOk())), "$.fingerprint");
    }

    protected ResultActions checkout(String plan, String fingerprint, String date, String key) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("plan", plan);
        body.put("fingerprint", fingerprint);
        if (date != null) {
            body.put("desiredDeliveryDate", date);
        }
        return owner.client().withHeader("Idempotency-Key", key)
                .post("/api/organizations/" + org + "/cart/checkout?branchId=" + branch, body);
    }

    /** The plan as in the cart, checked out with a fresh preview. */
    protected ResultActions checkoutAsIs() throws Exception {
        return checkout("AS_IS", fingerprint(), FAR, UUID.randomUUID().toString());
    }

    // ------------------------------------------------------------------------------------------------ the catalog

    protected UUID supplier(String name) {
        return supplier(name, true);
    }

    protected UUID supplier(String name, boolean published) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into supplier (id, name, published_at, source_kind, created_at, updated_at, version) "
                + "values (?, ?, " + (published ? "now()" : "null") + ", 'OPERATOR', now(), now(), 0)", id, name + " " + id);
        return id;
    }

    protected UUID product(String name) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into product (id, category_id, name_ru, brand, base_unit, review_status, created_at, updated_at, version) "
                + "values (?, ?, ?, 'Простор', 'L', 'VERIFIED', now(), now(), 0)", id, category, name + " " + id);
        return id;
    }

    /** A bottle of one litre priced per pack, in stock. */
    protected UUID bottle(UUID supplier, UUID product, String price) {
        return offer(supplier, product, "BOTTLE", 1, "1", "L", price, "PACK", "CONFIRMED", null);
    }

    protected UUID offer(UUID supplier, UUID product, String packKind, int inner, String content, String unit, String price,
            String per, String availability, UUID privateFor) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into offer (id, supplier_id, product_id, title, pack_kind, pack_inner_count, pack_content_value, "
                + "pack_content_unit, price_amount, price_currency, price_per, price_status, availability, status, visibility, "
                + "private_for_organization_id, source_kind, created_at, updated_at, version) values (?, ?, ?, ?, ?, ?, "
                + "cast(? as numeric), ?, cast(? as numeric), ?, ?, ?, ?, 'PUBLISHED', ?, ?, 'SUPPLIER', now(), now(), 0)",
                id, supplier, product, "Предложение " + id, packKind, inner, content, unit, price, price == null ? null : "KZT", per,
                price == null ? "UNKNOWN" : "FROM_SOURCE", availability, privateFor == null ? "PUBLIC" : "PRIVATE", privateFor);
        return id;
    }

    /** An offer sold by weight: a bag of 25 kg priced per kg, step 0.5, minimum 1. */
    protected UUID byWeight(UUID supplier, UUID product, String pricePerKg) {
        UUID id = offer(supplier, product, "BAG", 1, "25", "KG", pricePerKg, "KG", "CONFIRMED", null);
        jdbc.update("update offer set sold_by_weight = true, weight_step = 0.5, weight_min = 1 where id = ?", id);
        return id;
    }

    protected void terms(UUID supplier, String costKind, String cost, String minKind, String minAmount) {
        jdbc.update("insert into delivery_terms (supplier_id, min_order_kind, min_order_amount, min_order_currency, "
                + "min_order_includes_delivery, source_kind, created_at, updated_at, version) "
                + "values (?, ?, cast(? as numeric), ?, ?, 'OPERATOR', now(), now(), 0)", supplier, minKind, minAmount,
                minAmount == null ? null : "KZT", "AMOUNT".equals(minKind) ? "NO" : "UNKNOWN");
        jdbc.update("insert into delivery_zone_terms (id, supplier_id, zone_id, cost_kind, cost_amount, currency, lead_time_days) "
                + "values (?, ?, ?, ?, cast(? as numeric), ?, 1)", UUID.randomUUID(), supplier, zone, costKind, cost,
                cost == null ? null : "KZT");
    }

    protected static <T> T first(String body, String path) {
        @SuppressWarnings("unchecked")
        T value = (T) ((java.util.List<?>) JsonPath.read(body, path)).getFirst();
        return value;
    }
}
