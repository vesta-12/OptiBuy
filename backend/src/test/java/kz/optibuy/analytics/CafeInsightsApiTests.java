package kz.optibuy.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

import com.jayway.jsonpath.JsonPath;

/**
 * D-40: the year of a cafe and the active time of its people. The numbers are those of the organization of the path, and only a
 * cafe has them.
 */
class CafeInsightsApiTests extends AnalyticsTestSupport {

    private UUID dairy;
    private UUID mill;
    private UUID milkOffer;
    private UUID flourOffer;
    private UUID milkAtMill;

    private void shelves() {
        dairy = supplier("Алатау");
        mill = supplier("Мельница");
        terms(dairy, "FIXED", "1500", "NONE", null);
        terms(mill, "FIXED", "1000", "NONE", null);
        UUID milk = product("Молоко");
        milkOffer = bottle(dairy, milk, "500");
        milkAtMill = bottle(mill, milk, "520");
        flourOffer = bottle(mill, product("Мука"), "700");
    }

    // ------------------------------------------------------------------------------------------------ the numbers

    @Test
    void aCafeWithoutPurchasesHasAYearOfZerosWithTwelveMonths() throws Exception {
        insights(null).andExpect(status().isOk())
                .andExpect(jsonPath("$.year").value(today().getYear()))
                .andExpect(jsonPath("$.purchases").value(0))
                .andExpect(jsonPath("$.subOrders").value(0))
                .andExpect(jsonPath("$.suppliersUsed").value(0))
                .andExpect(jsonPath("$.spentKnown.amount").value("0.00"))
                .andExpect(jsonPath("$.medianPurchaseMinutes").value(nullValue()))
                .andExpect(jsonPath("$.activeMinutes").value(0.0))
                .andExpect(jsonPath("$.activeMinutesByArea", hasSize(7)))
                .andExpect(jsonPath("$.averageActiveMinutesPerPurchase").value(nullValue()))
                .andExpect(jsonPath("$.topProducts", hasSize(0)))
                .andExpect(jsonPath("$.topSuppliers", hasSize(0)))
                .andExpect(jsonPath("$.byMonth", hasSize(12)))
                .andExpect(jsonPath("$.byMonth[0].month").value(1))
                .andExpect(jsonPath("$.byMonth[11].month").value(12))
                .andExpect(jsonPath("$.pickupShare").value(nullValue()));
    }

    @Test
    void purchasesSuppliersProductsAndMoneyAreCountedForTheYear() throws Exception {
        shelves();
        // first purchase: milk of the dairy (4 x 500) and flour of the mill (2 x 700), two sub-orders
        buy(Map.of(milkOffer, "4", flourOffer, "2"));
        // second purchase: milk again, now of the dairy only (1 x 500)
        buy(Map.of(milkOffer, "1"));

        String year = body(insights(null).andExpect(status().isOk()));

        assertThat((Integer) JsonPath.read(year, "$.purchases")).isEqualTo(2);
        assertThat((Integer) JsonPath.read(year, "$.subOrders")).isEqualTo(3);
        assertThat((Integer) JsonPath.read(year, "$.suppliersUsed")).isEqualTo(2);
        // goods 2000 + 1400 + 500 and the known delivery of each sub-order: 1500 + 1000 + 1500
        assertThat((String) JsonPath.read(year, "$.spentKnown.amount")).isEqualTo("7900.00");
        assertThat((String) JsonPath.read(year, "$.topSuppliers[0].name")).startsWith("Алатау");
        assertThat((Integer) JsonPath.read(year, "$.topSuppliers[0].subOrders")).isEqualTo(2);
        assertThat((String) JsonPath.read(year, "$.topSuppliers[0].spentKnown.amount")).isEqualTo("5500.00");
        assertThat((Integer) JsonPath.read(year, "$.topSuppliers[1].subOrders")).isEqualTo(1);
        // the product bought twice is first, by the number of purchases that held it
        assertThat((Integer) JsonPath.read(year, "$.topProducts[0].times")).isEqualTo(2);
        assertThat((String) JsonPath.read(year, "$.topProducts[0].name")).startsWith("Предложение");
        assertThat((List<?>) JsonPath.read(year, "$.topProducts")).hasSize(2);
        int month = LocalDate.now(ALMATY).getMonthValue();
        assertThat((Integer) JsonPath.read(year, "$.byMonth[" + (month - 1) + "].purchases")).isEqualTo(2);
        assertThat((String) JsonPath.read(year, "$.byMonth[" + (month - 1) + "].spentKnown.amount")).isEqualTo("7900.00");
        assertThat((String) JsonPath.read(year, "$.byMonth[" + (month % 12) + "].spentKnown.amount"))
                .isEqualTo(month == 12 ? "0.00" : "0.00");
        assertThat((Object) JsonPath.read(year, "$.pickupShare")).isNotNull(); // there are sub-orders, none is a pickup
        assertThat(((Number) JsonPath.read(year, "$.pickupShare")).doubleValue()).isZero();
    }

    @Test
    void anotherYearHoldsOnlyItsOwnPurchases() throws Exception {
        shelves();
        buy(Map.of(milkOffer, "1"));
        jdbc.update("update purchase set created_at = created_at - interval '2 years' where organization_id = ?", org);
        jdbc.update("update sub_order set created_at = created_at - interval '2 years' where purchase_id in "
                + "(select id from purchase where organization_id = ?)", org);

        insights(null).andExpect(jsonPath("$.purchases").value(0));
        insights("year=" + (today().getYear() - 2)).andExpect(status().isOk()).andExpect(jsonPath("$.year").value(today().getYear() - 2))
                .andExpect(jsonPath("$.purchases").value(1)).andExpect(jsonPath("$.subOrders").value(1));
    }

    @Test
    void theMedianTimeOfAPurchaseIsFromTheFirstLineOfTheCartToTheCheckout() throws Exception {
        shelves();
        buy(Map.of(milkOffer, "1"));
        buy(Map.of(milkOffer, "1"));
        buy(Map.of(milkOffer, "1"));
        // a purchase stamps the earliest line of its cart: seconds, not null
        assertThat(jdbc.queryForObject("select count(*) from purchase where organization_id = ? and cart_started_at is not null",
                Integer.class, org)).isEqualTo(3);
        // 10, 30 and 20 minutes: the median is 20
        List<UUID> purchases = jdbc.queryForList("select id from purchase where organization_id = ? order by id", UUID.class, org);
        int[] minutes = {10, 30, 20};
        for (int i = 0; i < 3; i++) {
            jdbc.update("update purchase set cart_started_at = created_at - make_interval(mins => ?) where id = ?", minutes[i], purchases.get(i));
        }

        insights(null).andExpect(jsonPath("$.medianPurchaseMinutes").value(20.0));

        // a purchase made before D-40 has none, and so no median without any other
        jdbc.update("update purchase set cart_started_at = null where organization_id = ?", org);
        insights(null).andExpect(jsonPath("$.medianPurchaseMinutes").value(nullValue()));
    }

    @Test
    void thePickupShareIsTheShareOfSubOrdersMadeForPickup() throws Exception {
        shelves();
        jdbc.update("update delivery_terms set pickup_available = true where supplier_id = ?", dairy);
        put(milkOffer, "1").andExpect(status().isOk());
        owner.client().send(HttpMethod.PUT,
                "/api/organizations/" + org + "/cart/suppliers/" + dairy + "/pickup?branchId=" + branch, Map.of("pickup", true));
        put(flourOffer, "1").andExpect(status().isOk());
        checkoutAsIs().andExpect(status().isCreated());

        insights(null).andExpect(jsonPath("$.subOrders").value(2)).andExpect(jsonPath("$.pickupShare").value(0.5));
    }

    @Test
    void aWrongYearIsAValidationError() throws Exception {
        insights("year=1999").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        insights("year=2101").andExpect(status().isBadRequest());
        insights("year=abc").andExpect(status().isBadRequest());
    }

    @Test
    void aYearThatIsNotOverYetIsNotReady() throws Exception {
        // the tests open the current year on 1 January (optibuy.analytics.year-opens=01-01); a later year is never open
        int next = today().getYear() + 1;
        insights("year=" + next).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INSIGHTS_NOT_READY"))
                .andExpect(jsonPath("$.availableFrom").value(next + "-01-01"));
        insights("year=" + today().getYear()).andExpect(status().isOk());
    }

    // ------------------------------------------------------------------------------------------------ activity

    @Test
    void theActiveTimeIsSummedByAreaAndTurnedIntoMinutes() throws Exception {
        activity(Map.of("CATALOG", 120, "CART", 60)).andExpect(status().isNoContent());
        activity(Map.of("CATALOG", 60)).andExpect(status().isNoContent());

        insights(null).andExpect(jsonPath("$.activeMinutes").value(4.0))
                .andExpect(jsonPath("$.activeMinutesByArea[0].area").value("CATALOG"))
                .andExpect(jsonPath("$.activeMinutesByArea[0].minutes").value(3.0))
                .andExpect(jsonPath("$.activeMinutesByArea[3].area").value("CART"))
                .andExpect(jsonPath("$.activeMinutesByArea[3].minutes").value(1.0))
                .andExpect(jsonPath("$.activeMinutesByArea[1].minutes").value(0.0));
    }

    @Test
    void theActiveTimePerPurchaseIsTheActiveTimeDividedByThePurchases() throws Exception {
        shelves();
        buy(Map.of(milkOffer, "1"));
        buy(Map.of(milkOffer, "1"));
        activity(Map.of("CHECKOUT", 600)).andExpect(status().isNoContent());

        insights(null).andExpect(jsonPath("$.activeMinutes").value(10.0)).andExpect(jsonPath("$.averageActiveMinutesPerPurchase").value(5.0));
    }

    @Test
    void aUserCannotRecordMoreThanSixteenHoursADayAndTheRestIsDroppedSilently() throws Exception {
        for (int i = 0; i < 16; i++) {
            activity(Map.of("CATALOG", 3600)).andExpect(status().isNoContent());
        }
        insights(null).andExpect(jsonPath("$.activeMinutes").value(960.0));

        // over the cap: accepted, nothing added
        activity(Map.of("PRODUCT", 3600)).andExpect(status().isNoContent());
        insights(null).andExpect(jsonPath("$.activeMinutes").value(960.0));
        assertThat(jdbc.queryForObject("select coalesce(sum(seconds), 0) from cafe_activity_daily where organization_id = ?", Long.class, org))
                .isEqualTo(16 * 3600L);

        // another user of the same cafe has a day of its own
        TestUser colleague = registerAndLogin("an-colleague");
        owner.client().post("/api/organizations/" + org + "/members", Map.of("email", colleague.email(), "role", "MEMBER")).andExpect(status().isCreated());
        colleague.client().send(HttpMethod.POST, "/api/organizations/" + org + "/insights/activity",
                Map.of("seconds", Map.of("PRODUCT", 60))).andExpect(status().isNoContent());
        insights(null).andExpect(jsonPath("$.activeMinutes").value(961.0));
    }

    @Test
    void theCapFillsInTheOrderOfTheRequestAndKeepsWhatFits() throws Exception {
        for (int i = 0; i < 15; i++) {
            activity(Map.of("CATALOG", 3600)).andExpect(status().isNoContent());
        }
        // 3600 s are left: the first area takes 3000, the second the remaining 600 of 1000
        activity(new java.util.LinkedHashMap<>(Map.of("CART", 3000))).andExpect(status().isNoContent());
        activity(Map.of("CHECKOUT", 1000)).andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject("select coalesce(sum(seconds), 0) from cafe_activity_daily where organization_id = ?", Long.class, org))
                .isEqualTo(16 * 3600L);
        assertThat(jdbc.queryForObject("select seconds from cafe_activity_daily where organization_id = ? and area = 'CHECKOUT'",
                Integer.class, org)).isEqualTo(600);
    }

    @Test
    void aWrongBodyOfTheActivityIsAValidationErrorAndStoresNothing() throws Exception {
        activity(Map.of("CATALOG", 3601)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        activity(Map.of("CATALOG", -1)).andExpect(status().isBadRequest());
        activity(Map.of("CATALOG", 1.5)).andExpect(status().isBadRequest());
        activity(Map.of("CATALOG", "10")).andExpect(status().isBadRequest());
        activity(Map.of("LOGIN", 10)).andExpect(status().isBadRequest());
        activity(Map.of("catalog", 10)).andExpect(status().isBadRequest());
        // a valid area next to a wrong one: the whole request is refused
        activity(Map.of("CATALOG", 10, "CART", 4000)).andExpect(status().isBadRequest());
        owner.client().post("/api/organizations/" + org + "/insights/activity", Map.of("other", 1)).andExpect(status().isBadRequest());
        owner.client().post("/api/organizations/" + org + "/insights/activity", Map.of("seconds", "x")).andExpect(status().isBadRequest());
        owner.client().postRaw("/api/organizations/" + org + "/insights/activity", "[1]").andExpect(status().isBadRequest());

        assertThat(jdbc.queryForObject("select count(*) from cafe_activity_daily where organization_id = ?", Integer.class, org)).isZero();
        // the largest allowed value and zero are fine
        activity(Map.of("CATALOG", 3600, "CART", 0)).andExpect(status().isNoContent());
    }

    // ------------------------------------------------------------------------------------------------ whose numbers

    @Test
    void theYearAndTheActiveTimeOfOneCafeAreNotVisibleToAnother() throws Exception {
        shelves();
        buy(Map.of(milkOffer, "2"));
        activity(Map.of("CATALOG", 600)).andExpect(status().isNoContent());
        UUID first = org;

        newCafe();
        String other = body(insights(null).andExpect(status().isOk()));
        assertThat((Integer) JsonPath.read(other, "$.purchases")).isZero();
        assertThat(((Number) JsonPath.read(other, "$.activeMinutes")).doubleValue()).isZero();
        assertThat((List<?>) JsonPath.read(other, "$.topSuppliers")).isEmpty();

        // the other cafe cannot ask for the first one through its path, nor write into it
        owner.client().get("/api/organizations/" + first + "/insights").andExpect(status().isNotFound());
        owner.client().send(HttpMethod.POST, "/api/organizations/" + first + "/insights/activity",
                Map.of("seconds", Map.of("CATALOG", 60))).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("select coalesce(sum(seconds), 0) from cafe_activity_daily where organization_id = ?", Long.class, first))
                .isEqualTo(600L);
    }

    @Test
    void aSupplierOrganizationAndAnAnonymousClientHaveNoYear() throws Exception {
        newSupplier();

        supplierOwner.client().get("/api/organizations/" + supplierOrg + "/insights").andExpect(status().isNotFound());
        supplierOwner.client().send(HttpMethod.POST, "/api/organizations/" + supplierOrg + "/insights/activity",
                Map.of("seconds", Map.of("CATALOG", 60))).andExpect(status().isNotFound());
        newClient().get("/api/organizations/" + org + "/insights").andExpect(status().isUnauthorized());
    }
}
