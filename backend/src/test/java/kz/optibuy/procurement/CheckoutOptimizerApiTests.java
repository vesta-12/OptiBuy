package kz.optibuy.procurement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

import com.jayway.jsonpath.JsonPath;

import kz.optibuy.IntegrationTestSupport.TestUser;

/**
 * The optimizer behind the checkout, through the API (D-35): the options of the preview, locked lines and their need, the plan
 * and the options kept in the purchase, a plan that cannot be carried out, the marks of the café, and another café's data.
 */
class CheckoutOptimizerApiTests extends CartTestSupport {

    private UUID dairy;
    private UUID mill;
    private UUID milkAtDairy;
    private UUID milkAtMill;

    /** The dairy sells milk dearer with a dear delivery; the mill sells the same bottle cheaper with a cheap one. */
    private void milkAtTwoSuppliers() {
        dairy = supplier("Алатау");
        mill = supplier("Мельница");
        terms(dairy, "FIXED", "1500", "NONE", null);
        terms(mill, "FIXED", "500", "NONE", null);
        UUID milk = product("Молоко");
        milkAtDairy = bottle(dairy, milk, "520");
        milkAtMill = bottle(mill, milk, "500");
    }

    // ------------------------------------------------------------------------------------------------ the cart line

    @Test
    void aLockedLineKeepsItsFlagAndShowsItsNeedInTheBaseUnit() throws Exception {
        milkAtTwoSuppliers();

        put(milkAtDairy, "4", true).andExpect(status().isOk())
                .andExpect(jsonPath("$.lines[0].locked").value(true))
                .andExpect(jsonPath("$.lines[0].need.value").value("4"))
                .andExpect(jsonPath("$.lines[0].need.unit").value("L"));
        // omitted: not changed
        put(milkAtDairy, "6").andExpect(status().isOk()).andExpect(jsonPath("$.lines[0].locked").value(true))
                .andExpect(jsonPath("$.lines[0].need.value").value("6"));
        put(milkAtDairy, "6", false).andExpect(status().isOk()).andExpect(jsonPath("$.lines[0].locked").value(false));
    }

    @Test
    void aNewLineIsNotLockedByDefaultAndAPackOf12LitresGivesTwelveTimesTheNeed() throws Exception {
        UUID supplier = supplier("Алатау");
        terms(supplier, "FIXED", "500", "NONE", null);
        UUID box = offer(supplier, product("Молоко"), "CRATE", 12, "1", "L", "5000", "PACK", "CONFIRMED", null);

        put(box, "2").andExpect(status().isOk()).andExpect(jsonPath("$.lines[0].locked").value(false))
                .andExpect(jsonPath("$.lines[0].need.value").value("24"));
    }

    // ------------------------------------------------------------------------------------------------ the preview

    @Test
    void anEmptyOrPartialOptionsBodyMeansFalseForWhatIsLeftOut() throws Exception {
        UUID supplier = supplier("Алатау");
        terms(supplier, "FIXED", "500", "NONE", null);
        put(offer(supplier, product("Молоко"), "CRATE", 12, "1", "L", "5000", "PACK", "CONFIRMED", null), "1").andExpect(status().isOk());
        String url = "/api/organizations/" + org + "/cart/checkout-preview?branchId=" + branch;

        owner.client().post(url, java.util.Map.of()).andExpect(status().isOk())
                .andExpect(jsonPath("$.options.allowAlternatives").value(false))
                .andExpect(jsonPath("$.options.allowOverbuy").value(false));
        owner.client().post(url, java.util.Map.of("allowOverbuy", true)).andExpect(status().isOk())
                .andExpect(jsonPath("$.options.allowAlternatives").value(false))
                .andExpect(jsonPath("$.options.allowOverbuy").value(true));
    }

    @Test
    void thePreviewHasFourPlansEchoesItsOptionsAndCheapestWinsThere() throws Exception {
        milkAtTwoSuppliers();
        put(milkAtDairy, "4").andExpect(status().isOk());

        previewWith(true, true, FAR).andExpect(status().isOk())
                .andExpect(jsonPath("$.options.allowAlternatives").value(true))
                .andExpect(jsonPath("$.options.allowOverbuy").value(true))
                .andExpect(jsonPath("$.options.desiredDeliveryDate").value(FAR))
                .andExpect(jsonPath("$.plans", hasSize(4)))
                .andExpect(jsonPath("$.plans[0].kind").value("AS_IS"))
                .andExpect(jsonPath("$.plans[1].kind").value("CHEAPEST"))
                .andExpect(jsonPath("$.plans[2].kind").value("FEWER_DELIVERIES"))
                .andExpect(jsonPath("$.plans[3].kind").value("MY_SUPPLIERS"))
                .andExpect(jsonPath("$.plans[0].totals.total.amount").value("3580.00"))
                .andExpect(jsonPath("$.plans[1].totals.total.amount").value("2500.00"))
                .andExpect(jsonPath("$.plans[1].parts[0].supplier.id").value(mill.toString()))
                .andExpect(jsonPath("$.plans[1].parts[0].lines[0].change").value("SUPPLIER"))
                .andExpect(jsonPath("$.plans[1].parts[0].lines[0].cartOfferId").value(milkAtDairy.toString()))
                .andExpect(jsonPath("$.plans[1].parts[0].lines[0].need.value").value("4"))
                .andExpect(jsonPath("$.plans[1].parts[0].lines[0].purchased.value").value("4"))
                .andExpect(jsonPath("$.plans[1].parts[0].lines[0].overbuy").value(nullValue()))
                .andExpect(jsonPath("$.plans[1].confirmed").value(true))
                .andExpect(jsonPath("$.plans[1].differenceFromAsIs.amount").value("-1080.00"))
                .andExpect(jsonPath("$.plans[3].feasible").value(false))
                .andExpect(jsonPath("$.plans[3].unmet[0].reasons[0]").value("NOT_MY_SUPPLIER"))
                .andExpect(jsonPath("$.recommended").value("CHEAPEST"))
                .andExpect(jsonPath("$.calculatedAt").isNotEmpty())
                .andExpect(jsonPath("$.cartUpdatedAt").isNotEmpty());
    }

    @Test
    void theFingerprintDependsOnTheOptionsAndOnTheMarksOfTheCafe() throws Exception {
        milkAtTwoSuppliers();
        put(milkAtDairy, "4").andExpect(status().isOk());

        String plain = JsonPath.read(body(previewWith(false, false, null).andExpect(status().isOk())), "$.fingerprint");
        String overbuy = JsonPath.read(body(previewWith(false, true, null).andExpect(status().isOk())), "$.fingerprint");
        assertThat(overbuy).isNotEqualTo(plain);
        assertThat(fingerprint()).isEqualTo(plain);

        markSupplier(mill, "MINE");
        String marked = JsonPath.read(body(previewWith(false, false, null).andExpect(status().isOk())), "$.fingerprint");
        assertThat(marked).isNotEqualTo(plain);
    }

    @Test
    void mySuppliersPlanUsesOnlyTheSuppliersTheCafeMarkedAndABlockedOneIsNeverUsed() throws Exception {
        milkAtTwoSuppliers();
        put(milkAtDairy, "4").andExpect(status().isOk());
        markSupplier(dairy, "MINE");

        preview().andExpect(status().isOk())
                .andExpect(jsonPath("$.plans[3].feasible").value(true))
                .andExpect(jsonPath("$.plans[3].parts[0].supplier.id").value(dairy.toString()))
                .andExpect(jsonPath("$.plans[3].parts[0].mine").value(true))
                .andExpect(jsonPath("$.plans[3].parts[0].why", hasItem("MY_SUPPLIER")))
                .andExpect(jsonPath("$.plans[1].parts[0].supplier.id").value(mill.toString()));

        markSupplier(mill, "BLOCKED");
        preview().andExpect(status().isOk())
                .andExpect(jsonPath("$.plans[1].parts[0].supplier.id").value(dairy.toString()))
                .andExpect(jsonPath("$.plans[1].excluded[0].supplier.id").value(mill.toString()))
                .andExpect(jsonPath("$.plans[1].excluded[0].reason").value("BLOCKED"));
    }

    @Test
    void aSupplierWhoCannotDeliverByTheDesiredDateMakesThePlansInfeasibleWithTheReason() throws Exception {
        milkAtTwoSuppliers();
        put(milkAtDairy, "4").andExpect(status().isOk());
        String today = LocalDate.now(ZoneId.of("Asia/Almaty")).toString();

        // the lead time of both suppliers is one day
        previewWith(false, false, today).andExpect(status().isOk())
                .andExpect(jsonPath("$.plans[0].feasible").value(true))
                .andExpect(jsonPath("$.plans[1].feasible").value(false))
                .andExpect(jsonPath("$.plans[1].parts", hasSize(0)))
                .andExpect(jsonPath("$.plans[1].unmet[0].cartOfferId").value(milkAtDairy.toString()))
                .andExpect(jsonPath("$.plans[1].unmet[0].reasons", hasItem("TOO_LATE_FOR_DATE")))
                .andExpect(jsonPath("$.recommended").value("AS_IS"));
        String fingerprint = JsonPath.read(body(previewWith(false, false, today)), "$.fingerprint");
        checkoutWith("CHEAPEST", options(false, false, today), fingerprint, FAR).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PLAN_NOT_AVAILABLE"));
    }

    @Test
    void anUnknownDeliveryLeavesThePlanUnconfirmedWithAClarification() throws Exception {
        UUID supplier = supplier("Алатау");
        terms(supplier, "BY_AGREEMENT", null, "NONE", null);
        put(bottle(supplier, product("Молоко"), "500"), "4").andExpect(status().isOk());

        preview().andExpect(status().isOk())
                .andExpect(jsonPath("$.plans[1].confirmed").value(false))
                .andExpect(jsonPath("$.plans[1].totals.total").value(nullValue()))
                .andExpect(jsonPath("$.plans[1].clarifications[?(@.kind=='DELIVERY_UNKNOWN')].supplier.id").value(supplier.toString()));
    }

    // ------------------------------------------------------------------------------------------------ the checkout

    @Test
    void theCheckoutKeepsThePlanTheOptionsAndTheSnapshotOfEveryLine() throws Exception {
        milkAtTwoSuppliers();
        put(milkAtDairy, "4").andExpect(status().isOk());
        var chosen = options(false, true, FAR);
        String fingerprint = JsonPath.read(body(previewWith(false, true, FAR)), "$.fingerprint");

        checkoutWith("CHEAPEST", chosen, fingerprint, FAR).andExpect(status().isCreated())
                .andExpect(jsonPath("$.plan").value("CHEAPEST"))
                .andExpect(jsonPath("$.options.allowOverbuy").value(true))
                .andExpect(jsonPath("$.options.allowAlternatives").value(false))
                .andExpect(jsonPath("$.options.desiredDeliveryDate").value(FAR))
                .andExpect(jsonPath("$.totals.total.amount").value("2500.00"))
                .andExpect(jsonPath("$.subOrders", hasSize(1)))
                .andExpect(jsonPath("$.subOrders[0].supplier.id").value(mill.toString()))
                .andExpect(jsonPath("$.subOrders[0].lines[0].offerId").value(milkAtMill.toString()))
                .andExpect(jsonPath("$.subOrders[0].lines[0].need.value").value("4"))
                .andExpect(jsonPath("$.subOrders[0].lines[0].purchased.value").value("4"))
                .andExpect(jsonPath("$.subOrders[0].lines[0].overbuy").value(nullValue()))
                .andExpect(jsonPath("$.subOrders[0].lines[0].change").value("SUPPLIER"));
        assertThat(jdbc.queryForObject("select plan from purchase where organization_id = ?", String.class, org)).isEqualTo("CHEAPEST");
        // the cart is empty again
        getCart().andExpect(jsonPath("$.lines", hasSize(0)));
    }

    @Test
    void aCheckoutWithOtherOptionsThanThePreviewIsRefusedAsChanged() throws Exception {
        milkAtTwoSuppliers();
        put(milkAtDairy, "4").andExpect(status().isOk());
        String fingerprint = JsonPath.read(body(previewWith(false, false, null)), "$.fingerprint");

        checkoutWith("CHEAPEST", options(false, true, null), fingerprint, FAR).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OFFERS_CHANGED"));
    }

    // ------------------------------------------------------------------------------------------------ other cafés

    @Test
    void theMarksOfAnotherCafeDoNotChangeThePlansAndItsPreviewIsNotFound() throws Exception {
        milkAtTwoSuppliers();
        put(milkAtDairy, "4").andExpect(status().isOk());
        TestUser other = registerAndLogin("optimizer-intruder");
        UUID otherOrg = createOrganization(other, "Other", "CAFE");
        jdbc.update("insert into supplier_mark (organization_id, supplier_id, mark, marked_by_user_id, marked_at) values (?, ?, 'BLOCKED', ?, now())",
                otherOrg, mill, other.id());

        preview().andExpect(status().isOk()).andExpect(jsonPath("$.plans[1].parts[0].supplier.id").value(mill.toString()));
        other.client().post("/api/organizations/" + otherOrg + "/cart/checkout-preview?branchId=" + branch, options(true, true, null))
                .andExpect(status().isNotFound());
        other.client().send(HttpMethod.PUT, lineUrl(otherOrg, branch, milkAtDairy),
                java.util.Map.of("quantity", "2", "locked", true)).andExpect(status().isNotFound());
    }

    private void markSupplier(UUID supplier, String mark) {
        jdbc.update("delete from supplier_mark where organization_id = ? and supplier_id = ?", org, supplier);
        jdbc.update("insert into supplier_mark (organization_id, supplier_id, mark, marked_by_user_id, marked_at) values (?, ?, ?, ?, now())",
                org, supplier, mark, owner.id());
    }
}
