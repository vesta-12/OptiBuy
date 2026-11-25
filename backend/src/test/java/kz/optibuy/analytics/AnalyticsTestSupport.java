package kz.optibuy.analytics;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

import kz.optibuy.procurement.CartTestSupport;

/**
 * Cafes that put offers into their carts and check out, and a supplier organization that owns the supplier of those offers.
 * The fields of {@link CartTestSupport} ({@code owner}, {@code org}, {@code branch}) are "the cafe of the moment": {@link #newCafe()}
 * replaces them, so every helper of the cart works for the new cafe at once. The database is shared by all tests, so every test
 * makes its own supplier and its own cafes: the numbers of the supplier of a test are only that test's.
 */
abstract class AnalyticsTestSupport extends CartTestSupport {

    static final ZoneId ALMATY = ZoneId.of("Asia/Almaty");

    protected TestUser supplierOwner;
    protected UUID supplierOrg;
    protected UUID supplierId;
    /** The cafes made by {@link #newCafe()}: the owner and the branch, to act as one of them again. */
    private final Map<UUID, TestUser> cafeOwners = new java.util.HashMap<>();
    private final Map<UUID, UUID> cafeBranches = new java.util.HashMap<>();

    /** A supplier organization with its published profile and delivery terms for the zone of the cafes. */
    protected void newSupplier() throws Exception {
        supplierOwner = registerAndLogin("an-supplier");
        supplierOrg = createOrganization(supplierOwner, "Поставщик", "SUPPLIER");
        supplierOwner.client().get("/api/organizations/" + supplierOrg + "/supplier/profile").andExpect(status().isOk());
        supplierId = jdbc.queryForObject("select id from supplier where organization_id = ?", UUID.class, supplierOrg);
        publish(supplierId);
        terms(supplierId, "FIXED", "1000", "NONE", null);
    }

    protected void publish(UUID supplier) {
        jdbc.update("update supplier set verification_status = 'VERIFIED', published_at = now() where id = ?", supplier);
    }

    /** From now on the cafe of the moment is a new one, in the zone of the first. */
    protected void newCafe() throws Exception {
        owner = registerAndLogin("an-cafe");
        org = createOrganization(owner, "Кафе " + UUID.randomUUID(), "CAFE");
        branch = branchIn(owner, org, "Филиал", zone);
        cafeOwners.put(org, owner);
        cafeBranches.put(org, branch);
    }

    /** The cafe of the moment is one of those made by {@link #newCafe()} again. */
    protected void actAs(UUID cafe) {
        org = cafe;
        owner = cafeOwners.get(cafe);
        branch = cafeBranches.get(cafe);
    }

    protected static LocalDate today() {
        return LocalDate.now(ALMATY);
    }

    // ------------------------------------------------------------------------------------------------ what the cafe does

    protected ResultActions readProfile() throws Exception {
        return owner.client().get("/api/organizations/" + org + "/catalog/suppliers/" + supplierId + "?branchId=" + branch);
    }

    protected ResultActions readOffersOf(UUID product) throws Exception {
        return owner.client().get("/api/organizations/" + org + "/catalog/products/" + product + "/offers?branchId=" + branch);
    }

    /** The cafe of the moment puts the offers into the cart and checks out; returns the purchase. */
    protected String buy(Map<UUID, String> lines) throws Exception {
        for (Map.Entry<UUID, String> line : lines.entrySet()) {
            put(line.getKey(), line.getValue()).andExpect(status().isOk());
        }
        return body(checkoutAsIs().andExpect(status().isCreated()));
    }

    /** A mark of the first sub-order of the purchase. */
    protected void mark(String purchase, String type) throws Exception {
        String purchaseUrl = "/api/organizations/" + org + "/purchases/" + JsonPath.read(purchase, "$.id");
        String sub = purchaseUrl + "/sub-orders/" + JsonPath.read(purchase, "$.subOrders[0].id");
        Number version = JsonPath.read(body(owner.client().get(purchaseUrl).andExpect(status().isOk())), "$.subOrders[0].version");
        owner.client().post(sub + "/marks", Map.of("type", type, "version", version.longValue())).andExpect(status().isOk());
    }

    // ------------------------------------------------------------------------------------------------ what the supplier reads

    protected String analyticsPath(UUID organization, String query) {
        return "/api/organizations/" + organization + "/supplier/analytics" + (query == null ? "" : "?" + query);
    }

    protected ResultActions readAnalytics(String query) throws Exception {
        return supplierOwner.client().get(analyticsPath(supplierOrg, query));
    }

    /** The statistics of the supplier of the moment for the last week, as JSON text. */
    protected String lastWeek() throws Exception {
        return body(readAnalytics("from=" + today().minusDays(6) + "&to=" + today()).andExpect(status().isOk()));
    }

    protected ResultActions insights(String query) throws Exception {
        return owner.client().get("/api/organizations/" + org + "/insights" + (query == null ? "" : "?" + query));
    }

    protected ResultActions activity(Object seconds) throws Exception {
        return owner.client().send(HttpMethod.POST, "/api/organizations/" + org + "/insights/activity", Map.of("seconds", seconds));
    }
}
