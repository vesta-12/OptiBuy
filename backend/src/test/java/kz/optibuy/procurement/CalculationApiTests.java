package kz.optibuy.procurement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

import kz.optibuy.IntegrationTestSupport;
import kz.optibuy.procurement.service.Calculations;

/**
 * Calculations of a need (M-08; F-OPT-01..07; C-02, C-03, C-07, T-01, T-02, T-06). Products, suppliers, offers and
 * delivery terms have no write API for a café, so they are seeded by SQL. The database is shared by all tests: every test
 * makes its own café, zone, products and suppliers, and looks only at them.
 */
class CalculationApiTests extends IntegrationTestSupport {

    private static final String FAR = "2099-01-01";

    @Autowired
    private Calculations calculations;

    private TestUser owner;
    private UUID org;
    private UUID zone;
    private UUID branch;
    private UUID category;
    private UUID milk;   // litres
    private UUID flour;  // kilograms

    @BeforeEach
    void setUp() throws Exception {
        owner = registerAndLogin("calc-owner");
        org = createOrganization(owner, "Cafe", "CAFE");
        zone = insertDeliveryZone("Зона " + UUID.randomUUID(), null, false);
        branch = createBranchInZone(owner, org, "Филиал", zone);
        category = insertCategory(null, "c-" + UUID.randomUUID(), "Категория " + UUID.randomUUID(), null, 0, "[]", false);
        milk = insertProduct("Молоко " + UUID.randomUUID(), "Сүт " + UUID.randomUUID(), "L");
        flour = insertProduct("Мука " + UUID.randomUUID(), null, "KG");
    }

    // ---------------------------------------------------------------------------------------------- T-01, T-02, T-06

    @Test
    void t01FullyKnownConditionsGiveACompleteConfirmedVariant() throws Exception {
        UUID supplier = publishedSupplier("Алатау");
        terms(supplier, "FIXED", "1000", 1, "NONE", null);
        UUID milkOffer = offer(supplier, milk, 6, "1", "L", "3000", "CONFIRMED", null);
        offer(supplier, flour, 1, "10", "KG", "4000", "CONFIRMED", null);
        UUID cart = readyCart(List.of(item(milk, "12", "L"), item(flour, "20", "KG")));

        calculate(cart).andExpect(status().isCreated())
                .andExpect(header().string("Location", containsString("/calculations/")))
                .andExpect(jsonPath("$.outcome").value("COMPLETE"))
                .andExpect(jsonPath("$.stale").value(false))
                .andExpect(jsonPath("$.cartId").value(cart.toString()))
                .andExpect(jsonPath("$.variants", hasSize(1)))
                .andExpect(jsonPath("$.variants[0].preliminary").value(false))
                .andExpect(jsonPath("$.variants[0].totals.goodsKnown.amount").value("14000.00"))
                .andExpect(jsonPath("$.variants[0].totals.deliveryKnown.amount").value("1000.00"))
                .andExpect(jsonPath("$.variants[0].totals.total.amount").value("15000.00"))
                .andExpect(jsonPath("$.variants[0].totals.overbuyCost.amount").value("0.00"))
                .andExpect(jsonPath("$.variants[0].unknownParts", empty()))
                .andExpect(jsonPath("$.variants[0].uncoveredItemIds", empty()))
                .andExpect(jsonPath("$.openItemIds", empty()))
                .andExpect(jsonPath("$.reasons", empty()))
                .andExpect(jsonPath("$.variants[0].parts[0].supplier.id").value(supplier.toString()))
                .andExpect(jsonPath("$.variants[0].parts[0].supplier.isMySupplier").value(false))
                .andExpect(jsonPath("$.variants[0].parts[0].delivery.kind").value("KNOWN"))
                .andExpect(jsonPath("$.variants[0].parts[0].delivery.cost.amount").value("1000.00"))
                .andExpect(jsonPath("$.variants[0].parts[0].delivery.reason").doesNotExist())
                .andExpect(jsonPath("$.variants[0].parts[0].minimumOrder.rule.kind").value("NONE"))
                .andExpect(jsonPath("$.variants[0].parts[0].minimumOrder.met").value("YES"))
                .andExpect(jsonPath("$.variants[0].parts[0].lines[?(@.offerId=='" + milkOffer + "')].offerSnapshot.id")
                        .value(hasItem(milkOffer.toString())))
                .andExpect(jsonPath("$.variants[0].parts[0].lines[?(@.offerId=='" + milkOffer + "')].packs").value(hasItem(2)));
    }

    @Test
    void aCalculationSnapshotKeepsTheOfferAsItWasWhenThePriceChangesLater() throws Exception {
        UUID supplier = publishedSupplier("Снимок");
        terms(supplier, "FREE", null, 1, "NONE", null);
        UUID offer = offer(supplier, milk, 1, "1", "L", "700", "CONFIRMED", null);
        UUID cart = readyCart(List.of(item(milk, "10", "L")));
        String id = JsonPath.read(body(calculate(cart).andExpect(status().isCreated())), "$.id");

        jdbc.update("update offer set price_amount = 999 where id = ?", offer);

        owner.client().get(calcUrl(cart) + "/" + id).andExpect(status().isOk())
                .andExpect(jsonPath("$.variants[0].parts[0].lines[0].offerSnapshot.price.amount.amount").value("700.00"))
                .andExpect(jsonPath("$.variants[0].parts[0].lines[0].lineTotal.amount").value("7000.00"))
                .andExpect(jsonPath("$.variants[0].parts[0].delivery.kind").value("FREE"));
    }

    @Test
    void t02UnknownDeliveryAndAvailabilityKeepTheTotalUnconfirmed() throws Exception {
        UUID supplier = publishedSupplier("Договорная");
        terms(supplier, "BY_AGREEMENT", null, 1, "NONE", null);
        offer(supplier, milk, 6, "1", "L", "3000", "UNKNOWN", null);
        UUID cart = readyCart(List.of(item(milk, "12", "L")));

        calculate(cart).andExpect(status().isCreated())
                .andExpect(jsonPath("$.outcome").value("PARTIAL"))
                .andExpect(jsonPath("$.variants[0].preliminary").value(true))
                .andExpect(jsonPath("$.variants[0].totals.goodsKnown.amount").value("6000.00"))
                .andExpect(jsonPath("$.variants[0].totals.total").value(nullValue()))
                .andExpect(jsonPath("$.variants[0].parts[0].total").value(nullValue()))
                .andExpect(jsonPath("$.variants[0].parts[0].delivery.kind").value("UNKNOWN"))
                .andExpect(jsonPath("$.variants[0].parts[0].delivery.reason").value("BY_AGREEMENT"))
                .andExpect(jsonPath("$.variants[0].parts[0].delivery.cost").doesNotExist())
                .andExpect(jsonPath("$.variants[0].unknownParts", containsInAnyOrder("DELIVERY", "AVAILABILITY")));
    }

    @Test
    void aSupplierWithoutDeliveryTermsIsUnknownNeverFree() throws Exception {
        UUID supplier = publishedSupplier("Без условий");
        offer(supplier, milk, 1, "1", "L", "700", "CONFIRMED", null);
        UUID cart = readyCart(List.of(item(milk, "10", "L")));

        calculate(cart).andExpect(status().isCreated())
                .andExpect(jsonPath("$.outcome").value("PARTIAL"))
                .andExpect(jsonPath("$.variants[0].totals.total").value(nullValue()))
                .andExpect(jsonPath("$.variants[0].totals.goodsKnown.amount").value("7000.00"))
                .andExpect(jsonPath("$.variants[0].parts[0].delivery.kind").value("UNKNOWN"))
                .andExpect(jsonPath("$.variants[0].parts[0].minimumOrder.rule.kind").value("UNKNOWN"));
    }

    @Test
    void t06ExtraVolumeNeedsConsentAndThenTheFullCostIsCounted() throws Exception {
        UUID supplier = publishedSupplier("Упаковки по 12");
        terms(supplier, "FIXED", "2500", 1, "AMOUNT", "10000");
        offer(supplier, milk, 12, "1", "L", "7200", "CONFIRMED", null);
        UUID cart = readyCart(List.of(item(milk, "20", "L")));
        UUID itemId = firstItem(cart);

        calculate(cart).andExpect(status().isCreated())
                .andExpect(jsonPath("$.outcome").value("NO_FEASIBLE_OPTION"))
                .andExpect(jsonPath("$.variants", empty()))
                .andExpect(jsonPath("$.reasons[?(@.code=='OVERBUY_NOT_ALLOWED')].suggestion").value(hasItem("ALLOW_OVERBUY")))
                .andExpect(jsonPath("$.reasons[0].message").isNotEmpty());
        owner.client().get(cartUrl(cart)).andExpect(jsonPath("$.status").value("CALCULATED"))
                .andExpect(jsonPath("$.items[0].coverage").value("OPEN"));

        owner.client().patch(cartUrl(cart) + "/items/" + itemId, Map.of("allowOverbuy", true, "cartVersion", version(cart)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RECALCULATION_REQUIRED"));

        calculate(cart).andExpect(status().isCreated())
                .andExpect(jsonPath("$.outcome").value("COMPLETE"))
                .andExpect(jsonPath("$.variants[0].parts[0].lines[0].packs").value(2))
                .andExpect(jsonPath("$.variants[0].parts[0].lines[0].purchasedQuantity.value").value("24"))
                .andExpect(jsonPath("$.variants[0].parts[0].lines[0].neededQuantity.value").value("20"))
                .andExpect(jsonPath("$.variants[0].parts[0].lines[0].overbuy.value").value("4"))
                .andExpect(jsonPath("$.variants[0].parts[0].lines[0].overbuyCost.amount").value("2400.00"))
                .andExpect(jsonPath("$.variants[0].totals.goodsKnown.amount").value("14400.00"))
                .andExpect(jsonPath("$.variants[0].totals.deliveryKnown.amount").value("2500.00"))
                .andExpect(jsonPath("$.variants[0].totals.total.amount").value("16900.00"))
                .andExpect(jsonPath("$.variants[0].totals.overbuyCost.amount").value("2400.00"))
                .andExpect(jsonPath("$.variants[0].parts[0].minimumOrder.rule.kind").value("AMOUNT"))
                .andExpect(jsonPath("$.variants[0].parts[0].minimumOrder.rule.amount.amount").value("10000.00"))
                .andExpect(jsonPath("$.variants[0].parts[0].minimumOrder.met").value("YES"));
    }

    // ---------------------------------------------------------------------------------------- open items, coverage

    @Test
    void aCustomItemStaysOpenAndTheResultIsPartial() throws Exception {
        UUID supplier = publishedSupplier("С открытой");
        terms(supplier, "FIXED", "500", 1, "NONE", null);
        offer(supplier, milk, 1, "1", "L", "700", "CONFIRMED", null);
        UUID cart = readyCart(List.of(item(milk, "10", "L"),
                m("kind", "CUSTOM", "name", "Особая приправа", "quantity", m("value", "2", "unit", "KG"))));
        String customId = ((List<String>) JsonPath.read(body(owner.client().get(cartUrl(cart))), "$.items[?(@.kind=='CUSTOM')].id")).getFirst();

        calculate(cart).andExpect(status().isCreated())
                .andExpect(jsonPath("$.outcome").value("PARTIAL"))
                .andExpect(jsonPath("$.openItemIds", contains(customId)))
                .andExpect(jsonPath("$.variants[0].uncoveredItemIds", contains(customId)));

        owner.client().get(cartUrl(cart)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CALCULATED"))
                .andExpect(jsonPath("$.items[?(@.kind=='CUSTOM')].coverage").value(hasItem("OPEN")))
                .andExpect(jsonPath("$.items[?(@.kind=='CATALOG')].coverage").value(hasItem("COVERED")))
                .andExpect(jsonPath("$.latestCalculation.outcome").value("PARTIAL"))
                .andExpect(jsonPath("$.latestCalculation.stale").value(false));
    }

    @Test
    void calculatingDoesNotChangeTheVersionAndTheNeedIsCalculated() throws Exception {
        UUID supplier = publishedSupplier("Версия");
        terms(supplier, "FREE", null, 1, "NONE", null);
        offer(supplier, milk, 1, "1", "L", "700", "CONFIRMED", null);
        UUID cart = readyCart(List.of(item(milk, "10", "L")));
        long before = version(cart);

        calculate(cart).andExpect(status().isCreated()).andExpect(jsonPath("$.cartVersion").value(before));

        owner.client().get(cartUrl(cart)).andExpect(jsonPath("$.version").value(before))
                .andExpect(jsonPath("$.status").value("CALCULATED"))
                .andExpect(jsonPath("$.items[0].coverage").value("COVERED"))
                .andExpect(jsonPath("$.latestCalculation.stale").value(false));
    }

    // ------------------------------------------------------------------------------------------ preconditions, stale

    @Test
    void aNeedThatIsNotReadyAnswersWithWhatIsMissing() throws Exception {
        UUID cart = createCart(Map.of());

        calculate(cart).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CALCULATION_PRECONDITION"))
                .andExpect(jsonPath("$.missing", contains("BRANCH", "DELIVERY_DATE", "ITEMS")))
                .andExpect(jsonPath("$.detail").isNotEmpty());
    }

    @Test
    void aStaleVersionIsAConflictAndACheckedOutNeedIsReadOnly() throws Exception {
        UUID supplier = publishedSupplier("Конфликт");
        terms(supplier, "FREE", null, 1, "NONE", null);
        offer(supplier, milk, 1, "1", "L", "700", "CONFIRMED", null);
        UUID cart = readyCart(List.of(item(milk, "10", "L")));

        owner.client().post(calcUrl(cart), Map.of("cartVersion", version(cart) + 1)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));

        jdbc.update("update cart set status = 'CHECKED_OUT' where id = ?", cart);
        calculate(cart).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CART_CHECKED_OUT"));
    }

    @Test
    void aCalculationGoesStaleWhenTheNeedChangesAndANewOneIsFresh() throws Exception {
        UUID supplier = publishedSupplier("Устаревание");
        terms(supplier, "FREE", null, 1, "NONE", null);
        offer(supplier, milk, 1, "1", "L", "700", "CONFIRMED", null);
        offer(supplier, flour, 1, "10", "KG", "4000", "CONFIRMED", null);
        UUID cart = readyCart(List.of(item(milk, "10", "L")));
        long calculatedVersion = version(cart);
        String first = JsonPath.read(body(calculate(cart).andExpect(status().isCreated())), "$.id");
        owner.client().get(calcUrl(cart) + "/latest").andExpect(jsonPath("$.id").value(first))
                .andExpect(jsonPath("$.stale").value(false));

        addItem(cart, item(flour, "10", "KG")).andExpect(status().isCreated());

        owner.client().get(calcUrl(cart) + "/latest").andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(first)).andExpect(jsonPath("$.stale").value(true))
                .andExpect(jsonPath("$.cartVersion").value(calculatedVersion));
        owner.client().get(cartUrl(cart)).andExpect(jsonPath("$.status").value("RECALCULATION_REQUIRED"))
                .andExpect(jsonPath("$.latestCalculation.stale").value(true))
                .andExpect(jsonPath("$.items[?(@.productId=='" + milk + "')].coverage").value(hasItem("COVERED")))
                .andExpect(jsonPath("$.items[?(@.productId=='" + flour + "')].coverage").value(hasItem("NOT_CALCULATED")));
        owner.client().post(calcUrl(cart), Map.of("cartVersion", calculatedVersion)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));

        String second = JsonPath.read(body(calculate(cart).andExpect(status().isCreated())), "$.id");
        assertThat(second).isNotEqualTo(first);
        owner.client().get(calcUrl(cart) + "/latest").andExpect(jsonPath("$.id").value(second))
                .andExpect(jsonPath("$.stale").value(false));
        owner.client().get(calcUrl(cart) + "/" + first).andExpect(jsonPath("$.stale").value(true));
        owner.client().get(cartUrl(cart)).andExpect(jsonPath("$.status").value("CALCULATED"))
                .andExpect(jsonPath("$.items[*].coverage", contains("COVERED", "COVERED")));
    }

    @Test
    void latestIsNotFoundBeforeTheFirstCalculationAndByIdReturnsTheSameCalculation() throws Exception {
        UUID supplier = publishedSupplier("Последний");
        terms(supplier, "FREE", null, 1, "NONE", null);
        offer(supplier, milk, 1, "1", "L", "700", "CONFIRMED", null);
        UUID cart = readyCart(List.of(item(milk, "10", "L")));

        owner.client().get(calcUrl(cart) + "/latest").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        owner.client().get(cartUrl(cart)).andExpect(jsonPath("$.latestCalculation").value(nullValue()))
                .andExpect(jsonPath("$.items[0].coverage").value("NOT_CALCULATED"));

        String id = JsonPath.read(body(calculate(cart).andExpect(status().isCreated())), "$.id");
        String byId = body(owner.client().get(calcUrl(cart) + "/" + id).andExpect(status().isOk()));
        String latest = body(owner.client().get(calcUrl(cart) + "/latest").andExpect(status().isOk()));
        assertThat(byId).isEqualTo(latest);
        owner.client().get(calcUrl(cart) + "/" + UUID.randomUUID()).andExpect(status().isNotFound());
    }

    // -------------------------------------------------------------------------------------------- reasons, language

    @Test
    void reasonsAreWrittenInTheLanguageOfTheRequest() throws Exception {
        UUID cart = readyCart(List.of(item(milk, "10", "L")));

        String russian = JsonPath.read(body(calculate(cart).andExpect(status().isCreated())
                .andExpect(jsonPath("$.outcome").value("NO_FEASIBLE_OPTION"))
                .andExpect(jsonPath("$.reasons[0].code").value("NO_OFFERS_FOR_ITEM"))), "$.reasons[0].message");
        owner.client().withHeader("Accept-Language", "kk");
        String kazakh;
        try {
            kazakh = JsonPath.read(body(calculate(cart).andExpect(status().isCreated())), "$.reasons[0].message");
        } finally {
            owner.client().withoutHeader("Accept-Language");
        }

        assertThat(russian).startsWith("Нет подходящих предложений");
        assertThat(kazakh).startsWith("Қолайлы ұсыныстар жоқ");
        assertThat(russian).isNotEqualTo(kazakh).contains("Молоко");
        assertThat(kazakh).contains("Сүт");
    }

    // ----------------------------------------------------------------------------------- what the solver may see

    @Test
    void anotherCafesPrivateOfferIsNeverUsedAndTheOwnOneIs() throws Exception {
        UUID supplier = publishedSupplier("Личные цены");
        terms(supplier, "FREE", null, 1, "NONE", null);
        TestUser other = registerAndLogin("calc-other-private");
        UUID otherOrg = createOrganization(other, "Other", "CAFE");
        offer(supplier, milk, 1, "1", "L", "1", "CONFIRMED", otherOrg);
        UUID cart = readyCart(List.of(item(milk, "10", "L")));

        calculate(cart).andExpect(status().isCreated())
                .andExpect(jsonPath("$.outcome").value("NO_FEASIBLE_OPTION"))
                .andExpect(jsonPath("$.variants", empty()))
                .andExpect(jsonPath("$.reasons[0].code").value("NO_OFFERS_FOR_ITEM"));

        UUID own = offer(supplier, milk, 1, "1", "L", "800", "CONFIRMED", org);
        calculate(cart, version(cart)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.outcome").value("COMPLETE"))
                .andExpect(jsonPath("$.variants[0].parts[0].lines[0].offerId").value(own.toString()))
                .andExpect(jsonPath("$.variants[0].totals.goodsKnown.amount").value("8000.00"));
    }

    @Test
    void anUnpublishedSuppliersOffersAreNeverUsed() throws Exception {
        UUID hidden = insertSupplier(false, "Скрытый");
        terms(hidden, "FREE", null, 1, "NONE", null);
        offer(hidden, milk, 1, "1", "L", "1", "CONFIRMED", null);
        UUID cart = readyCart(List.of(item(milk, "10", "L")));

        calculate(cart).andExpect(status().isCreated())
                .andExpect(jsonPath("$.outcome").value("NO_FEASIBLE_OPTION"))
                .andExpect(jsonPath("$.variants", empty()));
    }

    @Test
    void offersThatAreNotPublishedOrNeedConfirmationAreNeverUsed() throws Exception {
        UUID supplier = publishedSupplier("Черновики");
        terms(supplier, "FREE", null, 1, "NONE", null);
        UUID draft = offer(supplier, milk, 1, "1", "L", "1", "CONFIRMED", null);
        UUID unsure = offer(supplier, milk, 1, "1", "L", "2", "CONFIRMED", null);
        jdbc.update("update offer set status = 'DRAFT' where id = ?", draft);
        jdbc.update("update offer set match_status = 'NEEDS_CONFIRMATION' where id = ?", unsure);
        UUID cart = readyCart(List.of(item(milk, "10", "L")));

        calculate(cart).andExpect(status().isCreated()).andExpect(jsonPath("$.outcome").value("NO_FEASIBLE_OPTION"));
    }

    @Test
    void myCalculationUsesOnlyTheSuppliersTheNeedAllows() throws Exception {
        UUID first = publishedSupplier("Первый");
        UUID second = publishedSupplier("Второй");
        terms(first, "FREE", null, 1, "NONE", null);
        terms(second, "FREE", null, 1, "NONE", null);
        offer(first, milk, 1, "1", "L", "700", "CONFIRMED", null);
        offer(second, milk, 1, "1", "L", "600", "CONFIRMED", null);
        UUID cart = readyCart(List.of(item(milk, "10", "L")));
        constraints(cart, "ANY", List.of(), List.of(second), null).andExpect(status().isOk());

        calculate(cart).andExpect(status().isCreated())
                .andExpect(jsonPath("$.variants[0].parts[0].supplier.id").value(first.toString()));

        constraints(cart, "SELECTED_ONLY", List.of(second), List.of(), null).andExpect(status().isOk());
        calculate(cart).andExpect(status().isCreated())
                .andExpect(jsonPath("$.variants[0].parts[0].supplier.id").value(second.toString()))
                .andExpect(jsonPath("$.variants[0].strategies", contains("SELECTED_SUPPLIERS_ONLY")));

        // TEMPORARY (D-27): "my suppliers" is not built, so no supplier is allowed
        constraints(cart, "MY_SUPPLIERS_ONLY", List.of(), List.of(), null).andExpect(status().isOk());
        calculate(cart).andExpect(status().isCreated())
                .andExpect(jsonPath("$.outcome").value("NO_FEASIBLE_OPTION"))
                .andExpect(jsonPath("$.variants", empty()))
                .andExpect(jsonPath("$.reasons[0].code").value("NO_OFFERS_FOR_ITEM"));
    }

    @Test
    void aZoneThatIsNotServedExcludesTheSupplierAndSaysWhy() throws Exception {
        UUID supplier = publishedSupplier("Другая зона");
        UUID elsewhere = insertDeliveryZone("Другая " + UUID.randomUUID(), null, false);
        terms(supplier, elsewhere, "FREE", null, 1, "NONE", null);
        offer(supplier, milk, 1, "1", "L", "700", "CONFIRMED", null);
        UUID cart = readyCart(List.of(item(milk, "10", "L")));

        calculate(cart).andExpect(status().isCreated())
                .andExpect(jsonPath("$.outcome").value("NO_FEASIBLE_OPTION"))
                .andExpect(jsonPath("$.reasons[?(@.code=='ZONE_NOT_COVERED')]", hasSize(1)));
    }

    // ------------------------------------------------------------------------------------------------ performance

    @Test
    void thirtyItemsAndTenSuppliersAreCalculatedInUnderFiveSeconds() throws Exception {
        List<UUID> products = new java.util.ArrayList<>();
        for (int i = 0; i < 30; i++) {
            products.add(insertProduct("Товар " + i + " " + UUID.randomUUID(), null, "L"));
        }
        for (int s = 0; s < 10; s++) {
            UUID supplier = publishedSupplier("Много " + s);
            terms(supplier, "FIXED", String.valueOf(500 + s * 100), 1, "AMOUNT", "5000");
            for (int i = 0; i < 30; i++) {
                offer(supplier, products.get(i), 1 + (i + s) % 6, "1", "L", String.valueOf(100 + ((i * 7 + s * 13) % 50)), "CONFIRMED", null);
            }
        }
        List<Map<String, Object>> items = new java.util.ArrayList<>();
        for (UUID product : products) {
            items.add(item(product, "24", "L"));
        }
        UUID cart = readyCart(items);

        long start = System.nanoTime();
        var result = calculations.calculate(org, owner.id(), cart, version(cart), Locale.forLanguageTag("ru"));
        Duration took = Duration.ofNanos(System.nanoTime() - start);

        assertThat(took).isLessThan(Duration.ofSeconds(5));
        assertThat(result.get("outcome").asString()).isIn("COMPLETE", "PARTIAL");
        assertThat(result.get("variants").size()).isGreaterThanOrEqualTo(1);
    }

    // ----------------------------------------------------------------------------------------------- isolation

    @Test
    void anotherCafeReachesNeitherMyNeedNorMyCalculation() throws Exception {
        UUID supplier = publishedSupplier("Изоляция");
        terms(supplier, "FREE", null, 1, "NONE", null);
        offer(supplier, milk, 1, "1", "L", "700", "CONFIRMED", null);
        UUID cart = readyCart(List.of(item(milk, "10", "L")));
        String calculation = JsonPath.read(body(calculate(cart).andExpect(status().isCreated())), "$.id");

        TestUser other = registerAndLogin("calc-other");
        UUID otherOrg = createOrganization(other, "Other", "CAFE");
        String mine = "/api/organizations/" + org + "/carts/" + cart + "/calculations";
        String theirs = "/api/organizations/" + otherOrg + "/carts/" + cart + "/calculations";

        // through my organization: not a member
        other.client().post(mine, Map.of("cartVersion", 1)).andExpect(status().isNotFound());
        other.client().get(mine + "/latest").andExpect(status().isNotFound());
        other.client().get(mine + "/" + calculation).andExpect(status().isNotFound());
        // through their own organization: my need is not theirs
        other.client().post(theirs, Map.of("cartVersion", 1)).andExpect(status().isNotFound());
        other.client().get(theirs + "/latest").andExpect(status().isNotFound());
        other.client().get(theirs + "/" + calculation).andExpect(status().isNotFound());
    }

    @Test
    void theCalculationOfAnotherNeedIsNotFoundThroughThisOne() throws Exception {
        UUID supplier = publishedSupplier("Две потребности");
        terms(supplier, "FREE", null, 1, "NONE", null);
        offer(supplier, milk, 1, "1", "L", "700", "CONFIRMED", null);
        UUID first = readyCart(List.of(item(milk, "10", "L")));
        UUID second = readyCart(List.of(item(milk, "20", "L")));
        String ofSecond = JsonPath.read(body(calculate(second).andExpect(status().isCreated())), "$.id");
        calculate(first).andExpect(status().isCreated());

        owner.client().get(calcUrl(first) + "/" + ofSecond).andExpect(status().isNotFound());
        owner.client().get(calcUrl(second) + "/" + ofSecond).andExpect(status().isOk());
    }

    @Test
    void aMemberReadsCalculationsButCannotMakeOne() throws Exception {
        UUID supplier = publishedSupplier("Участник");
        terms(supplier, "FREE", null, 1, "NONE", null);
        offer(supplier, milk, 1, "1", "L", "700", "CONFIRMED", null);
        UUID cart = readyCart(List.of(item(milk, "10", "L")));
        String id = JsonPath.read(body(calculate(cart).andExpect(status().isCreated())), "$.id");
        TestUser member = registerAndLogin("calc-member");
        owner.client().post("/api/organizations/" + org + "/members", Map.of("email", member.email(), "role", "MEMBER"))
                .andExpect(status().isCreated());

        member.client().post(calcUrl(cart), Map.of("cartVersion", version(cart))).andExpect(status().isForbidden());
        member.client().get(calcUrl(cart) + "/latest").andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id));
        member.client().get(calcUrl(cart) + "/" + id).andExpect(status().isOk());
    }

    @Test
    void withoutASessionNothingIsAnswered() throws Exception {
        UUID cart = readyCart(List.of(item(milk, "10", "L")));

        newClient().get(calcUrl(cart) + "/latest").andExpect(status().isUnauthorized());
        newClient().get(calcUrl(cart) + "/" + UUID.randomUUID()).andExpect(status().isUnauthorized());
        newClient().post(calcUrl(cart), Map.of("cartVersion", 1)).andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------------------------------------- helpers

    private String cartUrl(UUID cart) {
        return "/api/organizations/" + org + "/carts/" + cart;
    }

    private String calcUrl(UUID cart) {
        return cartUrl(cart) + "/calculations";
    }

    private ResultActions calculate(UUID cart) throws Exception {
        return calculate(cart, version(cart));
    }

    private ResultActions calculate(UUID cart, long cartVersion) throws Exception {
        return owner.client().post(calcUrl(cart), Map.of("cartVersion", cartVersion));
    }

    private long version(UUID cart) throws Exception {
        Number version = JsonPath.read(body(owner.client().get(cartUrl(cart))), "$.version");
        return version.longValue();
    }

    private UUID firstItem(UUID cart) throws Exception {
        return UUID.fromString(JsonPath.read(body(owner.client().get(cartUrl(cart))), "$.items[0].id"));
    }

    private UUID createCart(Map<String, Object> body) throws Exception {
        ResultActions created = owner.client().post("/api/organizations/" + org + "/carts", body);
        created.andExpect(status().isCreated());
        return UUID.fromString(JsonPath.read(body(created), "$.id"));
    }

    /** A need with the branch, the far date and the items: nothing is missing. */
    private UUID readyCart(List<Map<String, Object>> items) throws Exception {
        UUID cart = createCart(Map.of("branchId", branch));
        constraints(cart, "ANY", List.of(), List.of(), null).andExpect(status().isOk());
        for (Map<String, Object> item : items) {
            addItem(cart, item).andExpect(status().isCreated());
        }
        return cart;
    }

    private ResultActions addItem(UUID cart, Map<String, Object> item) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>(item);
        body.put("cartVersion", version(cart));
        return owner.client().post(cartUrl(cart) + "/items", body);
    }

    private ResultActions constraints(UUID cart, String mode, List<UUID> selected, List<UUID> excluded, Integer maxSuppliers)
            throws Exception {
        Map<String, Object> body = m("desiredDeliveryDate", FAR, "supplierMode", mode, "selectedSupplierIds", selected,
                "excludedSupplierIds", excluded, "version", version(cart));
        if (maxSuppliers != null) {
            body.put("maxSuppliers", maxSuppliers);
        }
        return owner.client().send(HttpMethod.PUT, cartUrl(cart) + "/constraints", body);
    }

    private static Map<String, Object> item(UUID product, String value, String unit) {
        return m("kind", "CATALOG", "productId", product, "quantity", m("value", value, "unit", unit));
    }

    private static Map<String, Object> m(Object... keysAndValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            map.put((String) keysAndValues[i], keysAndValues[i + 1]);
        }
        return map;
    }

    private UUID createBranchInZone(TestUser user, UUID organization, String name, UUID deliveryZone) throws Exception {
        ResultActions created = user.client().post("/api/organizations/" + organization + "/branches",
                Map.of("name", name, "address", Map.of("city", "ALMATY", "street", "ул. Абая", "building", "10"),
                        "deliveryZoneId", deliveryZone));
        created.andExpect(status().isCreated());
        return UUID.fromString(JsonPath.read(body(created), "$.id"));
    }

    private UUID publishedSupplier(String name) {
        return insertSupplier(true, name);
    }

    private UUID insertSupplier(boolean published, String name) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into supplier (id, name, published_at, source_kind, created_at, updated_at, version) "
                + "values (?, ?, " + (published ? "now()" : "null") + ", 'OPERATOR', now(), now(), 0)", id, name + " " + id);
        return id;
    }

    private UUID insertProduct(String nameRu, String nameKk, String baseUnit) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into product (id, category_id, name_ru, name_kk, base_unit, review_status, created_at, updated_at, "
                + "version) values (?, ?, ?, ?, ?, 'VERIFIED', now(), now(), 0)", id, category, nameRu, nameKk, baseUnit);
        return id;
    }

    /** An offer of a pack of {@code innerCount} × {@code content} {@code unit} priced per pack; {@code privateFor} makes it private. */
    private UUID offer(UUID supplier, UUID product, int innerCount, String content, String unit, String price,
            String availability, UUID privateFor) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into offer (id, supplier_id, product_id, title, pack_kind, pack_inner_count, pack_content_value, "
                + "pack_content_unit, price_amount, price_currency, price_per, price_status, availability, status, visibility, "
                + "private_for_organization_id, source_kind, created_at, updated_at, version) "
                + "values (?, ?, ?, ?, 'BOX', ?, cast(? as numeric), ?, cast(? as numeric), 'KZT', 'PACK', 'FROM_SOURCE', ?, "
                + "'PUBLISHED', ?, ?, 'SUPPLIER', now(), now(), 0)", id, supplier, product, "Предложение " + id, innerCount,
                content, unit, price, availability, privateFor == null ? "PUBLIC" : "PRIVATE", privateFor);
        return id;
    }

    private void terms(UUID supplier, String costKind, String cost, Integer leadTimeDays, String minKind, String minAmount) {
        terms(supplier, zone, costKind, cost, leadTimeDays, minKind, minAmount);
    }

    /** The supplier's delivery terms: one zone with the cost rule and the lead time, and the minimum order. */
    private void terms(UUID supplier, UUID forZone, String costKind, String cost, Integer leadTimeDays, String minKind,
            String minAmount) {
        jdbc.update("insert into delivery_terms (supplier_id, min_order_kind, min_order_amount, min_order_currency, "
                + "min_order_includes_delivery, source_kind, created_at, updated_at, version) "
                + "values (?, ?, cast(? as numeric), ?, ?, 'OPERATOR', now(), now(), 0)", supplier, minKind, minAmount,
                minAmount == null ? null : "KZT", "AMOUNT".equals(minKind) ? "NO" : "UNKNOWN");
        jdbc.update("insert into delivery_zone_terms (id, supplier_id, zone_id, cost_kind, cost_amount, currency, lead_time_days) "
                + "values (?, ?, ?, ?, cast(? as numeric), ?, ?)", UUID.randomUUID(), supplier, forZone, costKind, cost,
                cost == null ? null : "KZT", leadTimeDays);
    }
}
