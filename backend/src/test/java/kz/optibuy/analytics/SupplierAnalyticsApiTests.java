package kz.optibuy.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.jayway.jsonpath.JsonPath;

/**
 * D-40: the statistics of a supplier ({@code docs/api/11-analytics.md}). A cafe reads and buys, the supplier sees numbers only:
 * what was counted once a day, what was a real order, how many cafes (never which), what is known of the money.
 */
class SupplierAnalyticsApiTests extends AnalyticsTestSupport {

    private UUID milk;
    private UUID milkOffer;
    private UUID flourOffer;

    @BeforeEach
    void shelf() throws Exception {
        newSupplier();
        milk = product("Молоко");
        milkOffer = bottle(supplierId, milk, "500");
        flourOffer = bottle(supplierId, product("Мука"), "700");
    }

    // ------------------------------------------------------------------------------------------------ what a cafe looks at

    @Test
    void aProfileReadTwiceInADayIsOneView() throws Exception {
        readProfile().andExpect(status().isOk());
        readProfile().andExpect(status().isOk());

        readAnalytics(null).andExpect(status().isOk())
                .andExpect(jsonPath("$.funnel.profileViews").value(1))
                .andExpect(jsonPath("$.daily[?(@.date=='" + today() + "')].profileViews").value(1));
    }

    @Test
    void everyCafeCountsOnceAndTheirNumberStaysHiddenBelowThree() throws Exception {
        readProfile().andExpect(status().isOk());
        newCafe();
        readProfile().andExpect(status().isOk());

        readAnalytics(null).andExpect(jsonPath("$.funnel.profileViews").value(2))
                .andExpect(jsonPath("$.cafes.viewed").value(nullValue()));

        newCafe();
        readProfile().andExpect(status().isOk());

        readAnalytics(null).andExpect(jsonPath("$.funnel.profileViews").value(3))
                .andExpect(jsonPath("$.cafes.viewed").value(3));
    }

    @Test
    void theOffersShownOnTheProductPageAreCountedOncePerOfferAndDay() throws Exception {
        readOffersOf(milk).andExpect(status().isOk());
        readOffersOf(milk).andExpect(status().isOk());

        readAnalytics(null).andExpect(jsonPath("$.funnel.offerViews").value(1));

        // a second offer of the supplier for the same product is a second fact
        bottle(supplierId, milk, "480");
        readOffersOf(milk).andExpect(status().isOk());

        readAnalytics(null).andExpect(jsonPath("$.funnel.offerViews").value(2));
    }

    @Test
    void whatAReaderThatIsNotACafeOrCannotSeeIsNotCounted() throws Exception {
        // the supplier reads the catalog of its own organization: it is not a cafe, the answer is 404 and nothing is counted
        supplierOwner.client().get("/api/organizations/" + supplierOrg + "/catalog/suppliers/" + supplierId).andExpect(status().isNotFound());
        // a cafe asks for a supplier that is not published and for a product that does not exist: 404, nothing is counted
        UUID hidden = supplier("Скрытый", false);
        owner.client().get("/api/organizations/" + org + "/catalog/suppliers/" + hidden + "?branchId=" + branch).andExpect(status().isNotFound());
        owner.client().get("/api/organizations/" + org + "/catalog/products/" + UUID.randomUUID() + "/offers?branchId=" + branch)
                .andExpect(status().isNotFound());

        assertThat(jdbc.queryForObject("select count(*) from analytics_supplier_daily where supplier_id = ?", Integer.class, supplierId)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from analytics_supplier_daily where supplier_id = ?", Integer.class, hidden)).isZero();
        readAnalytics(null).andExpect(jsonPath("$.funnel.profileViews").value(0)).andExpect(jsonPath("$.funnel.offerViews").value(0));
    }

    @Test
    void aFailureOfTheStatisticsNeverFailsTheRead() throws Exception {
        // the facts of a supplier that was deleted meanwhile cannot be written (the key of the supplier is gone): the read still works
        jdbc.execute("alter table analytics_supplier_daily add constraint ck_test_never check (false) not valid");
        try {
            readProfile().andExpect(status().isOk());
            put(milkOffer, "1").andExpect(status().isOk());
        } finally {
            jdbc.execute("alter table analytics_supplier_daily drop constraint ck_test_never");
        }
        assertThat(jdbc.queryForObject("select count(*) from analytics_supplier_daily where supplier_id = ?", Integer.class, supplierId)).isZero();
    }

    // ------------------------------------------------------------------------------------------------ the cart and the orders

    @Test
    void anOfferPutIntoTheCartIsCountedOnceNoMatterHowOftenItsQuantityChanges() throws Exception {
        put(milkOffer, "1").andExpect(status().isOk());
        put(milkOffer, "3").andExpect(status().isOk());
        put(flourOffer, "1").andExpect(status().isOk());
        put(flourOffer, "100000").andExpect(status().isBadRequest()); // refused by the cart: not an add

        readAnalytics(null).andExpect(jsonPath("$.funnel.cartAdds").value(2))
                .andExpect(jsonPath("$.daily[?(@.date=='" + today() + "')].cartAdds").value(2));
    }

    @Test
    void aCheckoutMakesOrdersAndTheConfirmedMarkOfTheCafeMakesThemConfirmed() throws Exception {
        String purchase = buy(Map.of(milkOffer, "2", flourOffer, "1"));

        readAnalytics(null).andExpect(jsonPath("$.funnel.orders").value(1)).andExpect(jsonPath("$.funnel.confirmedOrders").value(0))
                .andExpect(jsonPath("$.daily[?(@.date=='" + today() + "')].orders").value(1))
                .andExpect(jsonPath("$.revenueKnown.amount").value("1700.00"))
                .andExpect(jsonPath("$.revenueKnown.currency").value("KZT"))
                .andExpect(jsonPath("$.averageOrderKnown.amount").value("1700.00"));

        mark(purchase, "SENT");
        mark(purchase, "CONFIRMED");

        readAnalytics(null).andExpect(jsonPath("$.funnel.orders").value(1)).andExpect(jsonPath("$.funnel.confirmedOrders").value(1));
    }

    @Test
    void anUnknownPriceIsNeverCountedAsZero() throws Exception {
        UUID noPrice = offer(supplierId, product("Сыр"), "BOTTLE", 1, "1", "L", null, "PACK", "CONFIRMED", null);

        buy(Map.of(milkOffer, "1", noPrice, "1"));

        // one known line of 500, one with no price: the sum is 500 and the average is of the one order that has a known line
        readAnalytics(null).andExpect(jsonPath("$.revenueKnown.amount").value("500.00"))
                .andExpect(jsonPath("$.averageOrderKnown.amount").value("500.00"))
                .andExpect(jsonPath("$.topOffers[?(@.name=='" + nameOf(noPrice) + "')].revenueKnown.amount").value("0.00"));
    }

    @Test
    void withoutAnyOrderTheMoneyIsZeroAndTheAverageIsUnknown() throws Exception {
        readAnalytics(null).andExpect(status().isOk())
                .andExpect(jsonPath("$.revenueKnown.amount").value("0.00"))
                .andExpect(jsonPath("$.averageOrderKnown").value(nullValue()))
                .andExpect(jsonPath("$.topOffers", hasSize(0)))
                .andExpect(jsonPath("$.pairs", hasSize(0)))
                .andExpect(jsonPath("$.cafes.ordered").value(nullValue()));
    }

    @Test
    void theTopOffersAreByOrdersAndCarryTheQuantityAndTheMoney() throws Exception {
        buy(Map.of(milkOffer, "2", flourOffer, "1"));
        newCafe();
        buy(Map.of(milkOffer, "3"));

        String analytics = lastWeek();

        assertThat((String) JsonPath.read(analytics, "$.topOffers[0].offerId")).isEqualTo(milkOffer.toString());
        assertThat((Integer) JsonPath.read(analytics, "$.topOffers[0].orders")).isEqualTo(2);
        assertThat((String) JsonPath.read(analytics, "$.topOffers[0].quantity")).isEqualTo("5");
        assertThat((String) JsonPath.read(analytics, "$.topOffers[0].revenueKnown.amount")).isEqualTo("2500.00");
        assertThat((String) JsonPath.read(analytics, "$.topOffers[1].offerId")).isEqualTo(flourOffer.toString());
        assertThat((String) JsonPath.read(analytics, "$.topOffers[0].saleUnitName")).isNotNull();
    }

    // ------------------------------------------------------------------------------------------------ new and returning cafes

    @Test
    void newAndReturningCafesAreCountedByTheirFirstOrderAndHiddenBelowThree() throws Exception {
        // three cafes bought long ago and buy again now, three others buy for the first time now
        UUID[] before = new UUID[3];
        for (int i = 0; i < 3; i++) {
            newCafe();
            buy(Map.of(milkOffer, "1"));
            before[i] = org;
        }
        jdbc.update("update sub_order set created_at = now() - interval '40 days' where supplier_id = ?", supplierId);
        for (int i = 0; i < 3; i++) {
            newCafe();
            buy(Map.of(milkOffer, "1"));
        }
        // the first two of the old cafes come back, and so does the third: buying again is "returning"
        for (UUID returning : before) {
            actAs(returning);
            buy(Map.of(milkOffer, "1"));
        }

        readAnalytics("from=" + today().minusDays(6) + "&to=" + today()).andExpect(status().isOk())
                .andExpect(jsonPath("$.cafes.ordered").value(6))
                .andExpect(jsonPath("$.cafes.new").value(3))
                .andExpect(jsonPath("$.cafes.returning").value(3))
                .andExpect(jsonPath("$.funnel.orders").value(6));
        // a period that holds only the old orders: three cafes, all new
        readAnalytics("from=" + today().minusDays(45) + "&to=" + today().minusDays(30))
                .andExpect(jsonPath("$.cafes.ordered").value(3)).andExpect(jsonPath("$.cafes.new").value(3))
                .andExpect(jsonPath("$.cafes.returning").value(nullValue()));
    }

    @Test
    void twoCafesAreNotEnoughToShowTheirNumber() throws Exception {
        buy(Map.of(milkOffer, "1"));
        newCafe();
        buy(Map.of(milkOffer, "1"));

        readAnalytics(null).andExpect(jsonPath("$.funnel.orders").value(2))
                .andExpect(jsonPath("$.cafes.ordered").value(nullValue()))
                .andExpect(jsonPath("$.cafes.new").value(nullValue()))
                .andExpect(jsonPath("$.cafes.returning").value(nullValue()));
    }

    // ------------------------------------------------------------------------------------------------ pairs

    @Test
    void aPairOfOffersIsShownFromThreeOrdersTogether() throws Exception {
        for (int i = 0; i < 2; i++) {
            newCafe();
            buy(Map.of(milkOffer, "1", flourOffer, "1"));
        }

        readAnalytics(null).andExpect(jsonPath("$.pairs", hasSize(0)));

        newCafe();
        buy(Map.of(milkOffer, "1", flourOffer, "1"));

        String analytics = lastWeek();
        assertThat((Integer) JsonPath.read(analytics, "$.pairs[0].together")).isEqualTo(3);
        assertThat(java.util.Set.of((String) JsonPath.read(analytics, "$.pairs[0].a.offerId"),
                (String) JsonPath.read(analytics, "$.pairs[0].b.offerId"))).containsExactlyInAnyOrder(milkOffer.toString(), flourOffer.toString());
        assertThat((String) JsonPath.read(analytics, "$.pairs[0].a.name")).isNotBlank();
        // two offers bought apart do not make a pair
        newCafe();
        buy(Map.of(milkOffer, "1"));
        assertThat((Integer) JsonPath.read(lastWeek(), "$.pairs[0].together")).isEqualTo(3);
    }

    // ------------------------------------------------------------------------------------------------ the period

    @Test
    void withoutParametersThePeriodIsTheLastThirtyDaysAndEveryDateIsThere() throws Exception {
        readAnalytics(null).andExpect(status().isOk())
                .andExpect(jsonPath("$.period.from").value(today().minusDays(29).toString()))
                .andExpect(jsonPath("$.period.to").value(today().toString()))
                .andExpect(jsonPath("$.daily", hasSize(30)))
                .andExpect(jsonPath("$.daily[0].date").value(today().minusDays(29).toString()))
                .andExpect(jsonPath("$.daily[0].orders").value(0))
                .andExpect(jsonPath("$.updatedAt").isNotEmpty());
    }

    @Test
    void aYearAndADayAreTheLongestAndShortestPeriods() throws Exception {
        readAnalytics("from=" + today().minusDays(365) + "&to=" + today()).andExpect(status().isOk()).andExpect(jsonPath("$.daily", hasSize(366)));
        readAnalytics("from=" + today() + "&to=" + today()).andExpect(status().isOk()).andExpect(jsonPath("$.daily", hasSize(1)));
    }

    @Test
    void aWrongPeriodIsAValidationError() throws Exception {
        readAnalytics("from=" + today() + "&to=" + today().minusDays(1)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED")).andExpect(jsonPath("$.errors[0].field").value("from"));
        readAnalytics("from=" + today().minusDays(366) + "&to=" + today()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        readAnalytics("from=yesterday").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void aPeriodCountsOnlyItsOwnDays() throws Exception {
        buy(Map.of(milkOffer, "1"));
        jdbc.update("update sub_order set created_at = now() - interval '10 days' where supplier_id = ?", supplierId);
        jdbc.update("update analytics_supplier_daily set day = day - 10 where supplier_id = ?", supplierId);

        readAnalytics("from=" + today().minusDays(6) + "&to=" + today()).andExpect(jsonPath("$.funnel.orders").value(0))
                .andExpect(jsonPath("$.funnel.cartAdds").value(0));
        readAnalytics("from=" + today().minusDays(12) + "&to=" + today().minusDays(8)).andExpect(jsonPath("$.funnel.orders").value(1))
                .andExpect(jsonPath("$.funnel.cartAdds").value(1))
                .andExpect(jsonPath("$.daily[?(@.date=='" + today().minusDays(10) + "')].orders").value(1));
    }

    // ------------------------------------------------------------------------------------------------ whose numbers

    @Test
    void aSupplierSeesOnlyItsOwnNumbersAndNeverANameOfACafe() throws Exception {
        String cafeName = jdbc.queryForObject("select name from organization where id = ?", String.class, org);
        readProfile().andExpect(status().isOk());
        buy(Map.of(milkOffer, "1"));

        // another supplier has its own page and sees nothing of the first one
        TestUser firstOwner = supplierOwner;
        UUID firstOrg = supplierOrg;
        newSupplier();
        String second = lastWeek();
        assertThat((Integer) JsonPath.read(second, "$.funnel.profileViews")).isZero();
        assertThat((Integer) JsonPath.read(second, "$.funnel.orders")).isZero();

        // the first supplier sees its own, and the answer names no cafe: not its name, not its id
        String first = body(firstOwner.client().get(analyticsPath(firstOrg, "from=" + today().minusDays(6) + "&to=" + today())).andExpect(status().isOk()));
        assertThat((Integer) JsonPath.read(first, "$.funnel.orders")).isEqualTo(1);
        assertThat(first).doesNotContain(cafeName).doesNotContain(org.toString()).doesNotContain(branch.toString());

        // the second supplier cannot read the page of the first one through its organization
        supplierOwner.client().get(analyticsPath(firstOrg, null)).andExpect(status().isNotFound());
    }

    @Test
    void aCafeAndAStrangerGetNotFoundOnTheSupplierRoute() throws Exception {
        owner.client().get(analyticsPath(org, null)).andExpect(status().isNotFound());
        owner.client().get(analyticsPath(supplierOrg, null)).andExpect(status().isNotFound());
        newAnonymous().get(analyticsPath(supplierOrg, null)).andExpect(status().isUnauthorized());
        owner.client().get(analyticsPath(UUID.randomUUID(), null)).andExpect(status().isNotFound());
    }

    @Test
    void theNumbersOfADemoSupplierAreCountedLikeAnyOther() throws Exception {
        jdbc.update("update supplier set source_kind = 'DEMO' where id = ?", supplierId);

        readProfile().andExpect(status().isOk());

        readAnalytics(null).andExpect(jsonPath("$.funnel.profileViews").value(1));
    }

    // ------------------------------------------------------------------------------------------------ helpers

    private kz.optibuy.ApiClient newAnonymous() {
        return newClient();
    }

    private String nameOf(UUID offer) {
        return jdbc.queryForObject("select title from offer where id = ?", String.class, offer);
    }
}
