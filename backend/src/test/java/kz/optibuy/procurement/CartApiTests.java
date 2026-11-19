package kz.optibuy.procurement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

import kz.optibuy.IntegrationTestSupport.TestUser;

/**
 * The cart of a branch (D-33; F-CRT-01..03; C-01, C-03; G-4, T-02, T-05): lines are offers with a quantity of sale units,
 * prices are current, an offer that a café may not see is "not found", and one café never reads or changes the cart of
 * another.
 */
class CartApiTests extends CartTestSupport {

    // ------------------------------------------------------------------------------------------------ reading

    @Test
    void aBranchWithNothingInItHasAnEmptyCartWithoutAnId() throws Exception {
        Long before = jdbc.queryForObject("select count(*) from cart", Long.class);

        getCart().andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(nullValue()))
                .andExpect(jsonPath("$.branch.id").value(branch.toString()))
                .andExpect(jsonPath("$.branch.deliveryZoneId").value(zone.toString()))
                .andExpect(jsonPath("$.lines", empty()))
                .andExpect(jsonPath("$.groups", empty()))
                .andExpect(jsonPath("$.totals.linesCount").value(0))
                .andExpect(jsonPath("$.totals.deliveriesCount").value(0))
                .andExpect(jsonPath("$.totals.goodsKnown.amount").value("0.00"))
                .andExpect(jsonPath("$.updatedAt").value(nullValue()));

        assertThat(jdbc.queryForObject("select count(*) from cart", Long.class)).as("a read makes no cart").isEqualTo(before);
    }

    @Test
    void aLineIsAddedChangedAndRemovedAndTheAnswerIsTheWholeCart() throws Exception {
        UUID supplier = supplier("Алатау");
        UUID milk = bottle(supplier, product("Молоко"), "500");

        put(milk, "2").andExpect(status().isOk())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.lines", hasSize(1)))
                .andExpect(jsonPath("$.lines[0].offerId").value(milk.toString()))
                .andExpect(jsonPath("$.lines[0].quantity").value("2"))
                .andExpect(jsonPath("$.lines[0].saleUnit.kind").value("PACK"))
                .andExpect(jsonPath("$.lines[0].saleUnit.label").value("1 л"))
                .andExpect(jsonPath("$.lines[0].unitPrice.amount").value("500.00"))
                .andExpect(jsonPath("$.lines[0].lineTotal.amount").value("1000.00"))
                .andExpect(jsonPath("$.lines[0].product.brand").value(nullValue()))
                .andExpect(jsonPath("$.lines[0].problem").value(nullValue()))
                .andExpect(jsonPath("$.lines[0].supplier.id").value(supplier.toString()));

        put(milk, "5").andExpect(status().isOk()).andExpect(jsonPath("$.lines", hasSize(1)))
                .andExpect(jsonPath("$.lines[0].quantity").value("5"))
                .andExpect(jsonPath("$.lines[0].lineTotal.amount").value("2500.00"));

        put(milk, "0").andExpect(status().isOk()).andExpect(jsonPath("$.lines", empty()));
        put(milk, "3").andExpect(status().isOk());
        owner.client().delete("/api/organizations/" + org + "/cart/lines/" + milk + "?branchId=" + branch)
                .andExpect(status().isOk()).andExpect(jsonPath("$.lines", empty()));
        put(milk, "3").andExpect(status().isOk());
        owner.client().delete("/api/organizations/" + org + "/cart?branchId=" + branch)
                .andExpect(status().isOk()).andExpect(jsonPath("$.lines", empty()));

        assertThat(jdbc.queryForObject("select count(*) from cart where organization_id = ? and status = 'ACTIVE'", Long.class, org))
                .as("one active cart of the branch").isEqualTo(1L);
    }

    @Test
    void linesAreGroupedBySupplierWithDeliveryAndMinimumOrderForTheZoneOfTheBranch() throws Exception {
        UUID dairy = supplier("Алатау");
        UUID mill = supplier("Мельница");
        terms(dairy, "FIXED", "1500", "AMOUNT", "5000");
        terms(mill, "FREE", null, "NONE", null);
        UUID milk = bottle(dairy, product("Молоко"), "500");
        UUID flour = bottle(mill, product("Мука"), "700");

        put(milk, "2").andExpect(status().isOk());
        put(flour, "1").andExpect(status().isOk())
                .andExpect(jsonPath("$.groups", hasSize(2)))
                .andExpect(jsonPath("$.groups[0].supplier.id").value(dairy.toString()))
                .andExpect(jsonPath("$.groups[0].goodsTotal.amount").value("1000.00"))
                .andExpect(jsonPath("$.groups[0].delivery.kind").value("KNOWN"))
                .andExpect(jsonPath("$.groups[0].delivery.cost.amount").value("1500.00"))
                .andExpect(jsonPath("$.groups[0].minimumOrder.rule.kind").value("AMOUNT"))
                .andExpect(jsonPath("$.groups[0].minimumOrder.met").value("NO"))
                .andExpect(jsonPath("$.groups[0].minimumOrder.shortfall.amount").value("4000.00"))
                .andExpect(jsonPath("$.groups[0].total.amount").value("2500.00"))
                .andExpect(jsonPath("$.groups[1].delivery.kind").value("FREE"))
                .andExpect(jsonPath("$.groups[1].minimumOrder.met").value("YES"))
                .andExpect(jsonPath("$.totals.goodsKnown.amount").value("1700.00"))
                .andExpect(jsonPath("$.totals.deliveryKnown.amount").value("1500.00"))
                .andExpect(jsonPath("$.totals.total.amount").value("3200.00"))
                .andExpect(jsonPath("$.totals.linesCount").value(2))
                .andExpect(jsonPath("$.totals.deliveriesCount").value(2));
    }

    @Test
    void anUnknownPriceAndAnUnknownDeliveryAreNeverZero() throws Exception {
        UUID supplier = supplier("Без условий");
        UUID known = bottle(supplier, product("Молоко"), "500");
        UUID unknown = offer(supplier, product("Кефир"), "BOTTLE", 1, "1", "L", null, "PACK", "UNKNOWN", null);

        put(known, "1").andExpect(status().isOk());
        put(unknown, "2").andExpect(status().isOk())
                .andExpect(jsonPath("$.lines[1].unitPrice").value(nullValue()))
                .andExpect(jsonPath("$.lines[1].lineTotal").value(nullValue()))
                .andExpect(jsonPath("$.lines[1].priceStatus").value("UNKNOWN"))
                .andExpect(jsonPath("$.groups[0].goodsTotal").value(nullValue()))
                .andExpect(jsonPath("$.groups[0].delivery.kind").value("UNKNOWN"))
                .andExpect(jsonPath("$.groups[0].minimumOrder.met").value("UNKNOWN"))
                .andExpect(jsonPath("$.groups[0].total").value(nullValue()))
                .andExpect(jsonPath("$.totals.total").value(nullValue()))
                .andExpect(jsonPath("$.totals.goodsKnown.amount").value("500.00"));
    }

    // ------------------------------------------------------------------------------------------------ quantity

    @Test
    void aPackIsAWholeNumberFromOneToNineThousandNineHundredNinetyNine() throws Exception {
        UUID milk = bottle(supplier("Алатау"), product("Молоко"), "500");

        for (String bad : new String[] {"1.5", "-1", "10000", "abc", "0.5", "2.000001", ""}) {
            put(milk, bad).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.errors[0].field").value("quantity"));
        }
        put(milk, "9999").andExpect(status().isOk());
        put(milk, "2.0").andExpect(status().isOk()).andExpect(jsonPath("$.lines[0].quantity").value("2"));
        assertThat(jdbc.queryForObject("select count(*) from cart_line where offer_id = ?", Long.class, milk)).isEqualTo(1L);
    }

    @Test
    void anOfferSoldByWeightTakesTheStepAndTheMinimumOfTheSupplier() throws Exception {
        UUID tomatoes = byWeight(supplier("Овощи"), product("Помидоры"), "1250");

        put(tomatoes, "2.5").andExpect(status().isOk())
                .andExpect(jsonPath("$.lines[0].saleUnit.kind").value("WEIGHT"))
                .andExpect(jsonPath("$.lines[0].saleUnit.unit").value("KG"))
                .andExpect(jsonPath("$.lines[0].saleUnit.step").value("0.5"))
                .andExpect(jsonPath("$.lines[0].saleUnit.min").value("1"))
                .andExpect(jsonPath("$.lines[0].saleUnit.label").value("кг"))
                .andExpect(jsonPath("$.lines[0].quantity").value("2.5"))
                .andExpect(jsonPath("$.lines[0].unitPrice.amount").value("1250.00"))
                .andExpect(jsonPath("$.lines[0].lineTotal.amount").value("3125.00"));
        for (String bad : new String[] {"0.5", "1.25", "2.2", "10000", "-1"}) {
            put(tomatoes, bad).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("quantity"));
        }
        put(tomatoes, "1").andExpect(status().isOk());
        put(tomatoes, "12").andExpect(status().isOk());
    }

    // ------------------------------------------------------------------------------------------------ what a café may add

    @Test
    void anOfferThatTheCafeMayNotSeeIsNotFound() throws Exception {
        UUID product = product("Молоко");
        UUID hiddenSupplier = offer(supplier("Скрытый", false), product, "BOTTLE", 1, "1", "L", "500", "PACK", "CONFIRMED", null);
        UUID draft = bottle(supplier("Черновик"), product, "500");
        jdbc.update("update offer set status = 'DRAFT' where id = ?", draft);
        UUID unverified = bottle(supplier("Непроверенный"), product("Сыр"), "500");
        jdbc.update("update product set review_status = 'UNREVIEWED', created_by_supplier_id = (select supplier_id from offer where id = ?) "
                + "where id = (select product_id from offer where id = ?)", unverified, unverified);

        for (UUID offer : new UUID[] {hiddenSupplier, draft, unverified, UUID.randomUUID()}) {
            put(offer, "1").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        }
        assertThat(jdbc.queryForObject("select count(*) from cart_line where cart_id in (select id from cart where organization_id = ?)",
                Long.class, org)).isZero();
    }

    @Test
    void thePrivateOfferOfAnotherCafeIsNotFoundAndTheOwnPrivateOfferIsFine() throws Exception {
        TestUser other = registerAndLogin("cart-other");
        UUID otherOrg = createOrganization(other, "Other", "CAFE");
        UUID product = product("Молоко");
        UUID supplier = supplier("Поставщик");
        UUID foreign = offer(supplier, product, "BOTTLE", 1, "1", "L", "300", "PACK", "CONFIRMED", otherOrg);
        UUID own = offer(supplier, product, "BOTTLE", 1, "1", "L", "310", "PACK", "CONFIRMED", org);

        put(foreign, "1").andExpect(status().isNotFound());
        put(own, "1").andExpect(status().isOk()).andExpect(jsonPath("$.lines[0].offerId").value(own.toString()));
    }

    @Test
    void anOfferThatIsAbsentCannotBePutIntoTheCart() throws Exception {
        UUID absent = offer(supplier("Алатау"), product("Молоко"), "BOTTLE", 1, "1", "L", "500", "PACK", "ABSENT", null);

        put(absent, "1").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("OFFER_UNAVAILABLE"));
        assertThat(jdbc.queryForObject("select count(*) from cart_line where offer_id = ?", Long.class, absent)).isZero();
    }

    @Test
    void aLineWhoseOfferIsGoneStaysWithAProblemAndLeavesTheGroupsAndTheTotals() throws Exception {
        UUID dairy = supplier("Алатау");
        UUID mill = supplier("Мельница");
        terms(dairy, "FIXED", "1500", "NONE", null);
        terms(mill, "FIXED", "1000", "NONE", null);
        UUID milk = bottle(dairy, product("Молоко"), "500");
        UUID flour = bottle(mill, product("Мука"), "700");
        put(milk, "2").andExpect(status().isOk());
        put(flour, "1").andExpect(status().isOk());

        jdbc.update("update offer set availability = 'ABSENT' where id = ?", milk);
        getCart().andExpect(status().isOk())
                .andExpect(jsonPath("$.lines", hasSize(2)))
                .andExpect(jsonPath("$.lines[0].problem").value("UNAVAILABLE"))
                .andExpect(jsonPath("$.lines[0].lineTotal").value(nullValue()))
                .andExpect(jsonPath("$.lines[1].problem").value(nullValue()))
                .andExpect(jsonPath("$.groups", hasSize(1)))
                .andExpect(jsonPath("$.groups[0].supplier.id").value(mill.toString()))
                .andExpect(jsonPath("$.totals.goodsKnown.amount").value("700.00"))
                .andExpect(jsonPath("$.totals.linesCount").value(1));

        jdbc.update("update supplier set published_at = null where id = ?", mill);
        getCart().andExpect(status().isOk())
                .andExpect(jsonPath("$.lines[1].problem").value("UNAVAILABLE"))
                .andExpect(jsonPath("$.lines[1].product.name").isNotEmpty())
                .andExpect(jsonPath("$.groups", empty()))
                .andExpect(jsonPath("$.totals.deliveriesCount").value(0));
    }

    // ------------------------------------------------------------------------------------------------ branches and access

    @Test
    void anArchivedBranchCanBeReadButNotChanged() throws Exception {
        UUID milk = bottle(supplier("Алатау"), product("Молоко"), "500");
        UUID second = branchIn(owner, org, "Второй", zone);
        owner.client().send(HttpMethod.PUT, lineUrl(org, second, milk), Map.of("quantity", "1")).andExpect(status().isOk());
        owner.client().post("/api/organizations/" + org + "/branches/" + second + "/archive", null).andExpect(status().isOk());

        owner.client().get(cartUrl(org, second)).andExpect(status().isOk()).andExpect(jsonPath("$.lines", hasSize(1)));
        owner.client().send(HttpMethod.PUT, lineUrl(org, second, milk), Map.of("quantity", "2")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BRANCH_ARCHIVED"));
        owner.client().delete("/api/organizations/" + org + "/cart?branchId=" + second).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BRANCH_ARCHIVED"));
        owner.client().post("/api/organizations/" + org + "/cart/checkout-preview?branchId=" + second, null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BRANCH_ARCHIVED"));
    }

    @Test
    void everyBranchHasItsOwnCart() throws Exception {
        UUID second = branchIn(owner, org, "Второй", zone);
        UUID milk = bottle(supplier("Алатау"), product("Молоко"), "500");

        put(milk, "2").andExpect(status().isOk());

        owner.client().get(cartUrl(org, second)).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(nullValue()))
                .andExpect(jsonPath("$.lines", empty()));
    }

    @Test
    void oneCafeNeverReadsOrChangesTheCartOfAnother() throws Exception {
        UUID milk = bottle(supplier("Алатау"), product("Молоко"), "500");
        put(milk, "4").andExpect(status().isOk());
        TestUser other = registerAndLogin("cart-intruder");
        UUID otherOrg = createOrganization(other, "Other", "CAFE");
        UUID otherBranch = branchIn(other, otherOrg, "Чужой", zone);

        // the other café's own cart is empty, and its own branch is its own
        other.client().get(cartUrl(otherOrg, otherBranch)).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(nullValue())).andExpect(jsonPath("$.lines", empty()));
        // my branch through the other café's path, or through mine: not found, never a cart
        other.client().get(cartUrl(otherOrg, branch)).andExpect(status().isNotFound());
        other.client().send(HttpMethod.PUT, lineUrl(otherOrg, branch, milk), Map.of("quantity", "1")).andExpect(status().isNotFound());
        other.client().delete("/api/organizations/" + otherOrg + "/cart?branchId=" + branch).andExpect(status().isNotFound());
        other.client().post("/api/organizations/" + otherOrg + "/cart/checkout-preview?branchId=" + branch, null)
                .andExpect(status().isNotFound());
        // my organization is not theirs at all
        other.client().get(cartUrl(org, branch)).andExpect(status().isNotFound());
        other.client().send(HttpMethod.PUT, lineUrl(org, branch, milk), Map.of("quantity", "1")).andExpect(status().isNotFound());

        getCart().andExpect(jsonPath("$.lines[0].quantity").value("4"));
        // and the same offer in the other café's own cart is its own line
        other.client().send(HttpMethod.PUT, lineUrl(otherOrg, otherBranch, milk), Map.of("quantity", "1")).andExpect(status().isOk());
        getCart().andExpect(jsonPath("$.lines[0].quantity").value("4"));
    }

    @Test
    void anAnalystReadsTheCartButCannotChangeIt() throws Exception {
        UUID milk = bottle(supplier("Алатау"), product("Молоко"), "500");
        put(milk, "1").andExpect(status().isOk());
        TestUser analyst = registerAndLogin("cart-analyst");
        owner.client().post("/api/organizations/" + org + "/members", Map.of("email", analyst.email(), "role", "MEMBER"))
                .andExpect(status().isCreated());

        analyst.client().get(cartUrl(org, branch)).andExpect(status().isOk()).andExpect(jsonPath("$.lines", hasSize(1)));
        analyst.client().send(HttpMethod.PUT, lineUrl(org, branch, milk), Map.of("quantity", "2")).andExpect(status().isForbidden());
        analyst.client().delete("/api/organizations/" + org + "/cart?branchId=" + branch).andExpect(status().isForbidden());
    }

    @Test
    void aSupplierOrganizationHasNoCart() throws Exception {
        TestUser supplierUser = registerAndLogin("cart-supplier-org");
        UUID supplierOrg = createOrganization(supplierUser, "Supplier", "SUPPLIER");

        supplierUser.client().get(cartUrl(supplierOrg, branch)).andExpect(status().isNotFound());
    }

    @Test
    void aMissingBranchIdIsABadRequest() throws Exception {
        owner.client().get("/api/organizations/" + org + "/cart").andExpect(status().isBadRequest());
    }
}
