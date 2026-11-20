package kz.optibuy.procurement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.jayway.jsonpath.JsonPath;

import kz.optibuy.IntegrationTestSupport.TestUser;

/**
 * The preview and the checkout of the cart (D-33; F-CRT-04, F-OPT-10, F-REQ-01, 02; C-10; T-02). Nothing is sent to a supplier:
 * a purchase holds a prepared request for each supplier, with only its own lines.
 */
class CheckoutApiTests extends CartTestSupport {

    private UUID dairy;
    private UUID mill;
    private UUID milkAtDairy;
    private UUID milkAtMill;
    private UUID flourAtMill;

    /** Dairy sells milk; the mill sells flour and the very same milk (same pack), a little dearer. */
    private void twoSuppliersWithCommonMilk() {
        dairy = supplier("Алатау");
        mill = supplier("Мельница");
        terms(dairy, "FIXED", "1500", "NONE", null);
        terms(mill, "FIXED", "1000", "NONE", null);
        UUID milk = product("Молоко");
        UUID flour = product("Мука");
        milkAtDairy = bottle(dairy, milk, "500");
        milkAtMill = bottle(mill, milk, "520");
        flourAtMill = bottle(mill, flour, "700");
    }

    private void fillCart() throws Exception {
        put(milkAtDairy, "4").andExpect(status().isOk());
        put(flourAtMill, "2").andExpect(status().isOk());
    }

    // ------------------------------------------------------------------------------------------------ preview

    @Test
    void withNothingToMergeThePreviewHasOnlyThePlanAsInTheCart() throws Exception {
        UUID a = supplier("Алатау");
        UUID b = supplier("Мельница");
        terms(a, "FIXED", "1500", "NONE", null);
        terms(b, "FIXED", "1000", "NONE", null);
        put(bottle(a, product("Молоко"), "500"), "2").andExpect(status().isOk());
        put(bottle(b, product("Мука"), "700"), "1").andExpect(status().isOk());

        preview().andExpect(status().isOk())
                .andExpect(jsonPath("$.plans", hasSize(4)))
                .andExpect(jsonPath("$.plans[0].kind").value("AS_IS"))
                .andExpect(jsonPath("$.plans[0].parts", hasSize(2)))
                .andExpect(jsonPath("$.plans[0].deliveriesCount").value(2))
                .andExpect(jsonPath("$.plans[0].replacements").value(0))
                .andExpect(jsonPath("$.plans[0].differenceFromAsIs").value(nullValue()))
                .andExpect(jsonPath("$.plans[0].totals.total.amount").value("4200.00"))
                .andExpect(jsonPath("$.plans[0].parts[0].lines[0].change").value(nullValue()))
                .andExpect(jsonPath("$.fingerprint").isNotEmpty())
                .andExpect(jsonPath("$.blockedOfferIds", empty()));
    }

    @Test
    void theSameProductInTheSamePackAtAnotherSupplierOffersFewerDeliveries() throws Exception {
        twoSuppliersWithCommonMilk();
        fillCart();

        preview().andExpect(status().isOk())
                .andExpect(jsonPath("$.plans", hasSize(4)))
                .andExpect(jsonPath("$.plans[0].kind").value("AS_IS"))
                .andExpect(jsonPath("$.plans[0].totals.total.amount").value("5900.00"))
                .andExpect(jsonPath("$.plans[1].kind").value("CHEAPEST"))
                .andExpect(jsonPath("$.plans[2].totals.total.amount").value("4480.00"))
                .andExpect(jsonPath("$.recommended").value("CHEAPEST"))
                .andExpect(jsonPath("$.plans[2].kind").value("FEWER_DELIVERIES"))
                .andExpect(jsonPath("$.plans[2].deliveriesCount").value(1))
                .andExpect(jsonPath("$.plans[2].replacements").value(1))
                .andExpect(jsonPath("$.plans[2].parts", hasSize(1)))
                .andExpect(jsonPath("$.plans[2].parts[0].supplier.id").value(mill.toString()))
                .andExpect(jsonPath("$.plans[2].parts[0].lines[?(@.offerId=='" + milkAtMill + "')].cartOfferId").value(milkAtDairy.toString()))
                .andExpect(jsonPath("$.plans[2].parts[0].lines[?(@.offerId=='" + milkAtMill + "')].change").value("SUPPLIER"))
                .andExpect(jsonPath("$.plans[2].totals.total.amount").value("4480.00"))
                .andExpect(jsonPath("$.plans[2].differenceFromAsIs.amount").value("-1420.00"));
    }

    @Test
    void anotherPackOfTheSameProductIsNotAnAlternative() throws Exception {
        twoSuppliersWithCommonMilk();
        jdbc.update("update offer set pack_inner_count = 6 where id = ?", milkAtMill);
        fillCart();

        preview().andExpect(status().isOk()).andExpect(jsonPath("$.plans", hasSize(4)))
                .andExpect(jsonPath("$.plans[2].deliveriesCount").value(2))
                .andExpect(jsonPath("$.plans[2].replacements").value(0));
    }

    @Test
    void anEmptyCartCannotBePreviewed() throws Exception {
        preview().andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CART_EMPTY"));
        UUID milk = bottle(supplier("Алатау"), product("Молоко"), "500");
        put(milk, "1").andExpect(status().isOk());
        owner.client().delete("/api/organizations/" + org + "/cart?branchId=" + branch).andExpect(status().isOk());
        preview().andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CART_EMPTY"));
    }

    @Test
    void theFingerprintIsStableUntilSomethingChanges() throws Exception {
        twoSuppliersWithCommonMilk();
        fillCart();
        String first = fingerprint();

        assertThat(fingerprint()).isEqualTo(first);
        jdbc.update("update offer set price_amount = price_amount + 1 where id = ?", flourAtMill);
        assertThat(fingerprint()).isNotEqualTo(first);
    }

    // ------------------------------------------------------------------------------------------------ checkout

    @Test
    void checkoutAsInTheCartMakesOneSubOrderPerSupplierWithOnlyItsOwnPart() throws Exception {
        twoSuppliersWithCommonMilk();
        fillCart();

        String purchase = body(checkoutAsIs().andExpect(status().isCreated())
                .andExpect(jsonPath("$.plan").value("AS_IS"))
                .andExpect(jsonPath("$.desiredDeliveryDate").value(FAR))
                .andExpect(jsonPath("$.saved").value(nullValue()))
                .andExpect(jsonPath("$.totals.total.amount").value("5900.00"))
                .andExpect(jsonPath("$.subOrders", hasSize(2)))
                .andExpect(jsonPath("$.statusCounts.PREPARED").value(2))
                .andExpect(jsonPath("$.branch.address.street").value("ул. Абая")));

        String dairySub = first(purchase, "$.subOrders[?(@.supplier.id=='" + dairy + "')]").toString();
        assertThat(dairySub).isNotBlank();
        String dairyText = first(purchase, "$.subOrders[?(@.supplier.id=='" + dairy + "')].requestText");
        String millText = first(purchase, "$.subOrders[?(@.supplier.id=='" + mill + "')].requestText");
        assertThat(dairyText).contains("4 × 1 л").contains("Cafe").contains("ул. Абая").contains("01.01.2099")
                .doesNotContain("Мельница").doesNotContain("500.00").doesNotContain("700.00");
        assertThat(millText).contains("2 × 1 л").doesNotContain("Алатау").doesNotContain("520.00");
        assertThat((String) first(purchase, "$.subOrders[?(@.supplier.id=='" + dairy + "')].lines[0].saleUnit.kind")).isEqualTo("PACK");
        assertThat((String) first(purchase, "$.subOrders[?(@.supplier.id=='" + dairy + "')].lines[0].quantity")).isEqualTo("4");
        assertThat((String) first(purchase, "$.subOrders[?(@.supplier.id=='" + dairy + "')].status")).isEqualTo("PREPARED");
        assertThat((Boolean) first(purchase, "$.subOrders[?(@.supplier.id=='" + dairy + "')].requestTextEdited")).isFalse();
        assertThat((String) first(purchase, "$.subOrders[?(@.supplier.id=='" + dairy + "')].events[0].type")).isEqualTo("CREATED");
        assertThat((String) first(purchase, "$.subOrders[?(@.supplier.id=='" + dairy + "')].delivery.kind")).isEqualTo("KNOWN");
    }

    @Test
    void checkoutOfTheFewerDeliveriesPlanMovesTheLineToTheOtherSupplier() throws Exception {
        twoSuppliersWithCommonMilk();
        fillCart();
        String fingerprint = fingerprint();

        String purchase = body(checkout("FEWER_DELIVERIES", fingerprint, FAR, UUID.randomUUID().toString())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.plan").value("FEWER_DELIVERIES"))
                .andExpect(jsonPath("$.subOrders", hasSize(1)))
                .andExpect(jsonPath("$.subOrders[0].supplier.id").value(mill.toString()))
                .andExpect(jsonPath("$.subOrders[0].lines", hasSize(2)))
                .andExpect(jsonPath("$.totals.total.amount").value("4480.00")));

        String text = JsonPath.read(purchase, "$.subOrders[0].requestText");
        assertThat(text).contains("4 × 1 л").contains("2 × 1 л").doesNotContain("Алатау");
        List<String> offers = JsonPath.read(purchase, "$.subOrders[0].lines[*].offerId");
        assertThat(offers).containsExactlyInAnyOrder(milkAtMill.toString(), flourAtMill.toString());
    }

    @Test
    void aLineSoldByWeightIsAskedInKilograms() throws Exception {
        UUID supplier = supplier("Овощи");
        UUID tomatoes = byWeight(supplier, product("Помидоры"), "1250");
        put(tomatoes, "2.5").andExpect(status().isOk());

        String purchase = body(checkoutAsIs().andExpect(status().isCreated()));

        assertThat((String) JsonPath.read(purchase, "$.subOrders[0].requestText")).contains("— 2,5 кг");
        assertThat((String) JsonPath.read(purchase, "$.subOrders[0].lines[0].saleUnit.kind")).isEqualTo("WEIGHT");
        assertThat((String) JsonPath.read(purchase, "$.subOrders[0].lines[0].lineTotal.amount")).isEqualTo("3125.00");
    }

    @Test
    void unknownPricesAndDeliveryBecomeQuestionsAndNeverZero() throws Exception {
        UUID supplier = supplier("Без условий");
        UUID unknown = offer(supplier, product("Кефир"), "BOTTLE", 1, "1", "L", null, "PACK", "UNKNOWN", null);
        put(unknown, "2").andExpect(status().isOk());

        String purchase = body(checkoutAsIs().andExpect(status().isCreated())
                .andExpect(jsonPath("$.totals.total").value(nullValue()))
                .andExpect(jsonPath("$.subOrders[0].total").value(nullValue()))
                .andExpect(jsonPath("$.subOrders[0].goodsTotal").value(nullValue()))
                .andExpect(jsonPath("$.subOrders[0].delivery.kind").value("UNKNOWN")));

        List<String> questions = JsonPath.read(purchase, "$.subOrders[0].openQuestions");
        assertThat(questions).hasSizeGreaterThanOrEqualTo(3);
        String text = JsonPath.read(purchase, "$.subOrders[0].requestText");
        questions.forEach(question -> assertThat(text).contains(question));
    }

    @Test
    void theCartIsEmptyAfterCheckoutAndTheNextOneStartsAgain() throws Exception {
        twoSuppliersWithCommonMilk();
        fillCart();
        checkoutAsIs().andExpect(status().isCreated());

        getCart().andExpect(status().isOk()).andExpect(jsonPath("$.id").value(nullValue())).andExpect(jsonPath("$.lines", empty()));
        checkout("AS_IS", "x", FAR, UUID.randomUUID().toString()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CART_EMPTY"));
        assertThat(jdbc.queryForObject("select count(*) from cart where branch_id = ? and status = 'CHECKED_OUT'", Long.class, branch))
                .isEqualTo(1L);
        assertThat(jdbc.queryForObject("select count(*) from cart_line where cart_id in "
                + "(select id from cart where branch_id = ? and status = 'CHECKED_OUT')", Long.class, branch)).as("history keeps the lines").isEqualTo(2L);

        put(milkAtDairy, "1").andExpect(status().isOk()).andExpect(jsonPath("$.lines", hasSize(1)));
        assertThat(jdbc.queryForObject("select count(*) from cart where branch_id = ? and status = 'ACTIVE'", Long.class, branch)).isEqualTo(1L);
    }

    // ------------------------------------------------------------------------------------------------ refusals

    @Test
    void aChangedPriceAfterThePreviewIsOffersChangedAndNothingIsMade() throws Exception {
        twoSuppliersWithCommonMilk();
        fillCart();
        String fingerprint = fingerprint();
        jdbc.update("update offer set price_amount = 999 where id = ?", milkAtDairy);

        checkout("AS_IS", fingerprint, FAR, UUID.randomUUID().toString()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OFFERS_CHANGED"));

        assertThat(jdbc.queryForObject("select count(*) from purchase where organization_id = ?", Long.class, org)).isZero();
        getCart().andExpect(jsonPath("$.lines", hasSize(2)));
    }

    @Test
    void aChangedDeliveryRuleAndAChangedQuantityAreChangedOffersToo() throws Exception {
        twoSuppliersWithCommonMilk();
        fillCart();
        String fingerprint = fingerprint();
        jdbc.update("update delivery_zone_terms set cost_amount = 4000 where supplier_id = ?", dairy);
        checkout("AS_IS", fingerprint, FAR, UUID.randomUUID().toString()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OFFERS_CHANGED"));

        String fresh = fingerprint();
        put(milkAtDairy, "5").andExpect(status().isOk());
        checkout("AS_IS", fresh, FAR, UUID.randomUUID().toString()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OFFERS_CHANGED"));
    }

    @Test
    void aPlanThatIsNotThereIsRefused() throws Exception {
        UUID a = supplier("Алатау");
        UUID b = supplier("Мельница");
        put(bottle(a, product("Молоко"), "500"), "2").andExpect(status().isOk());
        put(bottle(b, product("Мука"), "700"), "1").andExpect(status().isOk());

        checkout("MY_SUPPLIERS", fingerprint(), FAR, UUID.randomUUID().toString()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PLAN_NOT_AVAILABLE"));
        checkout("NONSENSE", fingerprint(), FAR, UUID.randomUUID().toString()).andExpect(status().isBadRequest());
    }

    @Test
    void aLineThatIsNotAvailableAnyMoreBlocksTheCheckoutAndNamesTheOffer() throws Exception {
        twoSuppliersWithCommonMilk();
        fillCart();
        jdbc.update("update offer set availability = 'ABSENT' where id = ?", flourAtMill);

        preview().andExpect(status().isOk()).andExpect(jsonPath("$.blockedOfferIds", contains(flourAtMill.toString())));
        checkout("AS_IS", fingerprint(), FAR, UUID.randomUUID().toString()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CART_HAS_UNAVAILABLE_LINES"))
                .andExpect(jsonPath("$.offerIds", contains(flourAtMill.toString())));
    }

    @Test
    void theDesiredDateIsRequiredAndNotInThePast() throws Exception {
        twoSuppliersWithCommonMilk();
        fillCart();
        String fingerprint = fingerprint();

        checkout("AS_IS", fingerprint, null, UUID.randomUUID().toString()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("desiredDeliveryDate"));
        checkout("AS_IS", fingerprint, "2020-01-01", UUID.randomUUID().toString()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("desiredDeliveryDate"));
        String today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Almaty")).toString();
        checkout("AS_IS", fingerprint, today, UUID.randomUUID().toString()).andExpect(status().isCreated());
    }

    @Test
    void aReplayWithTheSameKeyGivesTheSamePurchaseOnce() throws Exception {
        twoSuppliersWithCommonMilk();
        fillCart();
        String fingerprint = fingerprint();
        String key = UUID.randomUUID().toString();

        String first = body(checkout("AS_IS", fingerprint, FAR, key).andExpect(status().isCreated()));
        String second = body(checkout("AS_IS", fingerprint, FAR, key).andExpect(status().isCreated()));

        assertThat((String) JsonPath.read(second, "$.id")).isEqualTo(JsonPath.read(first, "$.id"));
        assertThat(jdbc.queryForObject("select count(*) from purchase where organization_id = ?", Long.class, org)).isEqualTo(1L);
        checkout("AS_IS", fingerprint, "2099-02-02", key).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
    }

    @Test
    void checkoutWithoutAnIdempotencyKeyIsABadRequest() throws Exception {
        twoSuppliersWithCommonMilk();
        fillCart();

        owner.client().post("/api/organizations/" + org + "/cart/checkout?branchId=" + branch,
                java.util.Map.of("plan", "AS_IS", "fingerprint", fingerprint(), "desiredDeliveryDate", FAR))
                .andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------------------------------------ isolation

    @Test
    void anotherCafeCannotPreviewOrCheckOutMyCart() throws Exception {
        twoSuppliersWithCommonMilk();
        fillCart();
        String fingerprint = fingerprint();
        TestUser other = registerAndLogin("checkout-intruder");
        UUID otherOrg = createOrganization(other, "Other", "CAFE");

        other.client().post("/api/organizations/" + otherOrg + "/cart/checkout-preview?branchId=" + branch, null)
                .andExpect(status().isNotFound());
        other.client().withHeader("Idempotency-Key", UUID.randomUUID().toString())
                .post("/api/organizations/" + otherOrg + "/cart/checkout?branchId=" + branch,
                        java.util.Map.of("plan", "AS_IS", "fingerprint", fingerprint, "desiredDeliveryDate", FAR))
                .andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("select count(*) from purchase", Long.class)).isEqualTo(
                jdbc.queryForObject("select count(*) from purchase where organization_id <> ?", Long.class, org));
    }

    @Test
    void anAnalystCanPreviewButNotCheckOut() throws Exception {
        twoSuppliersWithCommonMilk();
        fillCart();
        TestUser analyst = registerAndLogin("checkout-analyst");
        owner.client().post("/api/organizations/" + org + "/members", java.util.Map.of("email", analyst.email(), "role", "MEMBER"))
                .andExpect(status().isCreated());

        analyst.client().post("/api/organizations/" + org + "/cart/checkout-preview?branchId=" + branch, null).andExpect(status().isOk());
        analyst.client().withHeader("Idempotency-Key", UUID.randomUUID().toString())
                .post("/api/organizations/" + org + "/cart/checkout?branchId=" + branch,
                        java.util.Map.of("plan", "AS_IS", "fingerprint", fingerprint(), "desiredDeliveryDate", FAR))
                .andExpect(status().isForbidden());
    }
}
