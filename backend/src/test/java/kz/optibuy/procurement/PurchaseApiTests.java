package kz.optibuy.procurement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

import kz.optibuy.ApiClient;
import kz.optibuy.IntegrationTestSupport;

/**
 * Checkout, requests to suppliers, marks, history and repeat (M-09; F-REQ-01..07, F-HIS-01..03; C-04, C-10, C-11, T-02..T-04).
 * Products, suppliers, offers and delivery terms have no write API for a café, so they are seeded by SQL. The database is
 * shared: every test makes its own café, zone, products and suppliers and looks only at them.
 */
class PurchaseApiTests extends IntegrationTestSupport {

    private static final String FAR = "2099-01-01";

    private TestUser owner;
    private UUID org;
    private UUID zone;
    private UUID branch;
    private UUID category;
    private UUID milk;
    private UUID flour;

    @BeforeEach
    void setUp() throws Exception {
        owner = registerAndLogin("buy-owner");
        org = createOrganization(owner, "Cafe", "CAFE");
        zone = insertDeliveryZone("Зона " + UUID.randomUUID(), null, false);
        branch = createBranchInZone(owner, org, "Филиал", zone);
        category = insertCategory(null, "c-" + UUID.randomUUID(), "Категория " + UUID.randomUUID(), null, 0, "[]", false);
        milk = insertProduct("Молоко " + UUID.randomUUID(), "L");
        flour = insertProduct("Мука " + UUID.randomUUID(), "KG");
    }

    // ------------------------------------------------------------------------------------------------ checkout

    @Test
    void checkoutMakesOneSubOrderPerSupplierWithOnlyItsOwnPart() throws Exception {
        Seed s = twoSuppliers();

        String body = body(checkout(s.cart).andExpect(status().isCreated()));

        assertThat((List<?>) JsonPath.read(body, "$.subOrders")).hasSize(2);
        assertThat((String) one(body, "$.subOrders[?(@.supplier.id=='" + s.dairy + "')].status")).isEqualTo("PREPARED");
        String dairyText = one(body, "$.subOrders[?(@.supplier.id=='" + s.dairy + "')].requestText");
        String millText = one(body, "$.subOrders[?(@.supplier.id=='" + s.mill + "')].requestText");
        assertThat(dairyText).contains(s.milkName).doesNotContain(s.flourName).doesNotContain(s.millName).doesNotContain("1000");
        assertThat(millText).contains(s.flourName).doesNotContain(s.milkName).doesNotContain(s.dairyName).doesNotContain("3000");
        assertThat(dairyText).contains("Cafe").contains("ул. Абая").contains("01.01.2099");
        assertThat((Integer) JsonPath.read(body, "$.statusCounts.PREPARED")).isEqualTo(2);
        assertThat((Boolean) JsonPath.read(body, "$.needsRecalculation")).isFalse();
        assertThat((String) JsonPath.read(body, "$.branch.address.street")).isEqualTo("ул. Абая");
        owner.client().get(cartUrl(s.cart)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CHECKED_OUT"))
                .andExpect(jsonPath("$.purchaseId").value(JsonPath.<String>read(body, "$.id")));
    }

    @Test
    void aPreliminaryVariantCanBeCheckedOutAndUnknownsBecomeQuestions() throws Exception {
        UUID supplier = supplier("Без условий");
        offer(supplier, milk, 6, "1", "L", "3000", "UNKNOWN");
        UUID cart = readyCart(List.of(item(milk, "12", "L")));

        String body = body(checkout(cart).andExpect(status().isCreated()));

        assertThat((Boolean) JsonPath.read(body, "$.variantSnapshot.preliminary")).isTrue();
        assertThat((Object) JsonPath.read(body, "$.variantSnapshot.totals.total")).isNull();
        assertThat((Object) JsonPath.read(body, "$.subOrders[0].total")).isNull();
        assertThat((String) JsonPath.read(body, "$.subOrders[0].delivery.kind")).isEqualTo("UNKNOWN");
        List<String> questions = JsonPath.read(body, "$.subOrders[0].openQuestions");
        assertThat(questions).hasSizeGreaterThanOrEqualTo(2);
        String text = JsonPath.read(body, "$.subOrders[0].requestText");
        questions.forEach(question -> assertThat(text).contains(question));
    }

    @Test
    void aStaleCalculationAndAChangedOfferAreConflicts() throws Exception {
        Seed s = twoSuppliers();
        Map<String, Object> request = checkoutBody(s.cart);
        owner.client().patch(cartUrl(s.cart) + "/items/" + firstItem(s.cart), Map.of("note", "Изменили", "cartVersion", version(s.cart)))
                .andExpect(status().isOk());
        request.put("cartVersion", version(s.cart));
        post(cartUrl(s.cart) + "/checkout", request).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RECALCULATION_REQUIRED"));

        Map<String, Object> fresh = checkoutBody(s.cart);
        jdbc.update("update offer set price_amount = 999 where id = ?", s.milkOffer);
        post(cartUrl(s.cart) + "/checkout", fresh).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OFFERS_CHANGED"))
                .andExpect(jsonPath("$.changedOfferIds", hasItem(s.milkOffer.toString())))
                .andExpect(jsonPath("$.changedOfferIds", not(hasItem(s.flourOffer.toString()))));
        owner.client().get(cartUrl(s.cart)).andExpect(jsonPath("$.status").value("CALCULATED"));
    }

    @Test
    void aChangedDeliveryRuleIsAChangedOffer() throws Exception {
        Seed s = twoSuppliers();
        Map<String, Object> request = checkoutBody(s.cart);
        jdbc.update("update delivery_zone_terms set cost_amount = 4000 where supplier_id = ?", s.dairy);

        post(cartUrl(s.cart) + "/checkout", request).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("OFFERS_CHANGED"))
                .andExpect(jsonPath("$.changedOfferIds", hasItem(s.milkOffer.toString())));
    }

    @Test
    void aReplayWithTheSameKeyGivesTheSamePurchaseAndASecondCheckoutIsRefused() throws Exception {
        Seed s = twoSuppliers();
        Map<String, Object> request = checkoutBody(s.cart);
        String key = UUID.randomUUID().toString();

        String first = body(owner.client().withHeader("Idempotency-Key", key).post(cartUrl(s.cart) + "/checkout", request)
                .andExpect(status().isCreated()));
        String again = body(owner.client().withHeader("Idempotency-Key", key).post(cartUrl(s.cart) + "/checkout", request)
                .andExpect(status().isCreated()));

        assertThat((String) JsonPath.read(again, "$.id")).isEqualTo(JsonPath.<String>read(first, "$.id"));
        assertThat(jdbc.queryForObject("select count(*) from purchase where cart_id = ?", Long.class, s.cart)).isEqualTo(1L);
        request.put("cartVersion", version(s.cart));
        post(cartUrl(s.cart) + "/checkout", request).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CART_CHECKED_OUT"))
                .andExpect(jsonPath("$.purchaseId").value(JsonPath.<String>read(first, "$.id")));
    }

    @Test
    void aCalculationWithoutAVariantCannotBeCheckedOut() throws Exception {
        UUID cart = readyCart(List.of(item(milk, "12", "L"))); // no offers at all
        String calculation = body(owner.client().post(cartUrl(cart) + "/calculations", Map.of("cartVersion", version(cart)))
                .andExpect(status().isCreated()));
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("calculationId", JsonPath.read(calculation, "$.id"));
        request.put("variantId", UUID.randomUUID());
        request.put("cartVersion", version(cart));

        post(cartUrl(cart) + "/checkout", request).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NO_FEASIBLE_OPTION"));
    }

    // ------------------------------------------------------------------------------------------------ marks

    @Test
    void theTableOfTransitionsIsExact() throws Exception {
        String[] types = {"SENT", "CONFIRMED", "CHANGED", "DECLINED"};
        Map<String, Map<String, String>> table = Map.of(
                "PREPARED", Map.of("SENT", "AWAITING_CONFIRMATION"),
                "AWAITING_CONFIRMATION", Map.of("CONFIRMED", "CONFIRMED_BY_USER", "CHANGED", "CHANGED_BY_USER", "DECLINED", "DECLINED_BY_USER"),
                "CHANGED_BY_USER", Map.of("CONFIRMED", "CONFIRMED_BY_USER", "CHANGED", "CHANGED_BY_USER", "DECLINED", "DECLINED_BY_USER"),
                "CONFIRMED_BY_USER", Map.of("CHANGED", "CHANGED_BY_USER", "DECLINED", "DECLINED_BY_USER"),
                "DECLINED_BY_USER", Map.of());
        for (String from : table.keySet()) {
            for (String type : types) {
                Purchase p = purchase();
                jdbc.update("update sub_order set status = ? where id = ?", from, p.sub);
                ResultActions result = "CHANGED".equals(type) ? owner.client().post(subUrl(p) + "/marks", Map.of("type", type,
                        "version", subVersion(p), "newTerms", Map.of("deliveryDate", "2099-01-02"))) : mark(p, type);
                String expected = table.get(from).get(type);
                if (expected == null) {
                    result.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_TRANSITION"));
                } else {
                    result.andExpect(status().isOk()).andExpect(jsonPath("$.status").value(expected));
                }
            }
        }
    }

    @Test
    void changedTermsKeepThePreviousOnesAndLeaveThePublicOfferAlone() throws Exception {
        Seed s = twoSuppliers();
        Purchase p = purchaseOf(s);
        String purchase = body(owner.client().get(purchaseUrl(p)));
        String line = one(purchase, "$.subOrders[?(@.id=='" + p.sub + "')].lines[0].id");
        mark(p, "SENT").andExpect(status().isOk());

        mark(p, "CHANGED").andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("newTerms"));
        Map<String, Object> terms = Map.of("lines", List.of(Map.of("lineId", line, "price",
                Map.of("amount", Map.of("amount", "1500.00", "currency", "KZT"), "per", "PACK"))),
                "delivery", Map.of("kind", "KNOWN", "cost", Map.of("amount", "2000.00", "currency", "KZT")), "deliveryDate", "2099-01-02");
        Map<String, Object> request = new LinkedHashMap<>(Map.of("type", "CHANGED", "comment", "Цена выросла", "newTerms", terms));
        request.put("version", subVersion(p));
        owner.client().post(subUrl(p) + "/marks", request).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CHANGED_BY_USER")).andExpect(jsonPath("$.termsChanged").value(true))
                .andExpect(jsonPath("$.events[-1:].type").value(hasItem("MARKED_CHANGED")))
                .andExpect(jsonPath("$.events[-1:].markedByUser").value(hasItem(true)))
                .andExpect(jsonPath("$.events[-1:].by.id").value(hasItem(owner.id().toString())))
                .andExpect(jsonPath("$.events[-1:].newTerms.deliveryDate").value(hasItem("2099-01-02")))
                .andExpect(jsonPath("$.events[-1:].previousTerms.delivery.kind").exists())
                .andExpect(jsonPath("$.events[-1:].previousTerms.deliveryDate").value(hasItem("2099-01-01")))
                .andExpect(jsonPath("$.events[-1:].previousTerms.lines[0].lineId").value(hasItem(line)))
                .andExpect(jsonPath("$.goodsTotal.amount").value("%s".formatted(PurchaseApiTests.<String>one(purchase,
                        "$.subOrders[?(@.id=='" + p.sub + "')].goodsTotal.amount"))));
        owner.client().get(purchaseUrl(p)).andExpect(jsonPath("$.needsRecalculation").value(true));
        assertThat(jdbc.queryForObject("select price_amount from offer where id = ?", java.math.BigDecimal.class, s.milkOffer))
                .isEqualByComparingTo("1000");
        assertThat(jdbc.queryForObject("select price_amount from offer where id = ?", java.math.BigDecimal.class, s.flourOffer))
                .isEqualByComparingTo("3000");
    }

    @Test
    void anOpenedChannelIsNotAMarkAndHistoryOnlyGrows() throws Exception {
        Purchase p = purchase();
        owner.client().get(purchaseUrl(p)).andExpect(jsonPath("$.subOrders[0].status").value("PREPARED"));
        mark(p, "SENT").andExpect(status().isOk());
        Long events = jdbc.queryForObject("select count(*) from sub_order_event where sub_order_id = ?", Long.class, p.sub);
        assertThat(events).isEqualTo(2L);
        mark(p, "SENT").andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("select count(*) from sub_order_event where sub_order_id = ?", Long.class, p.sub)).isEqualTo(2L);
    }

    // ------------------------------------------------------------------------------------------------ the text

    @Test
    void theTextIsEditedResetAndGuardedByTheVersion() throws Exception {
        Purchase p = purchase();
        String generated = JsonPath.read(body(owner.client().get(purchaseUrl(p))), "$.subOrders[0].requestText");
        long version = subVersion(p);

        owner.client().send(HttpMethod.PUT, subUrl(p) + "/request-text", Map.of("text", "Мой текст", "version", version))
                .andExpect(status().isOk()).andExpect(jsonPath("$.requestText").value("Мой текст"))
                .andExpect(jsonPath("$.requestTextEdited").value(true)).andExpect(jsonPath("$.version").value(version + 1))
                .andExpect(jsonPath("$.events[-1:].type").value(hasItem("TEXT_EDITED")));
        owner.client().send(HttpMethod.PUT, subUrl(p) + "/request-text", Map.of("text", "Ещё", "version", version))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));
        owner.client().send(HttpMethod.PUT, subUrl(p) + "/request-text", Map.of("text", "  ", "version", version + 1))
                .andExpect(status().isBadRequest());
        owner.client().post(subUrl(p) + "/request-text/reset", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.requestText").value(generated)).andExpect(jsonPath("$.requestTextEdited").value(false));
    }

    @Test
    void theKazakhTextIsInKazakh() throws Exception {
        Seed s = twoSuppliers();

        String body = body(owner.client().withHeader("Accept-Language", "kk").withHeader("Idempotency-Key", UUID.randomUUID().toString())
                .post(cartUrl(s.cart) + "/checkout", checkoutBody(s.cart)).andExpect(status().isCreated()));

        assertThat((String) JsonPath.read(body, "$.subOrders[0].requestText")).contains("Сәлеметсіз бе").contains("Мекенжай");
    }

    // ------------------------------------------------------------------------------------------------ history, repeat

    @Test
    void repeatMakesANewDraftWithoutDateAndPrices() throws Exception {
        Seed s = twoSuppliers();
        Purchase p = purchaseOf(s);
        UUID otherBranch = createBranchInZone(owner, org, "Другой", zone);

        String repeated = body(post(purchaseUrl(p) + "/repeat", Map.of()).andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DRAFT")).andExpect(jsonPath("$.constraints.desiredDeliveryDate").value(nullValue()))
                .andExpect(jsonPath("$.repeatedFromPurchaseId").value(p.id.toString()))
                .andExpect(jsonPath("$.purchaseId").value(nullValue())).andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.branch.id").value(branch.toString())).andExpect(jsonPath("$.latestCalculation").value(nullValue())));
        assertThat(repeated).doesNotContain("price").doesNotContain("Price");
        assertThat((String) JsonPath.read(repeated, "$.id")).isNotEqualTo(s.cart.toString());

        post(purchaseUrl(p) + "/repeat", Map.of("branchId", otherBranch)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.branch.id").value(otherBranch.toString()));
        post(purchaseUrl(p) + "/revise", null).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.constraints.desiredDeliveryDate").value(FAR)).andExpect(jsonPath("$.branch.id").value(branch.toString()));
    }

    @Test
    void aProductThatIsGoneBecomesAFreeItemWithANote() throws Exception {
        Seed s = twoSuppliers();
        Purchase p = purchaseOf(s);
        jdbc.update("update product set archived = true where id = ?", milk);

        post(purchaseUrl(p) + "/repeat", Map.of()).andExpect(status().isCreated())
                .andExpect(jsonPath("$.items[0].kind").value("CUSTOM"))
                .andExpect(jsonPath("$.items[0].note").value(containsString("каталоге")));
    }

    @Test
    void theHistoryIsFilteredAndPaged() throws Exception {
        Seed s = twoSuppliers();
        Purchase p = purchaseOf(s);
        Purchase second = purchaseOf(twoSuppliers());
        mark(p, "SENT").andExpect(status().isOk());
        String url = "/api/organizations/" + org + "/purchases";

        owner.client().get(url + "?page=0&size=20&sort=createdAt,desc").andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(second.id.toString()))
                .andExpect(jsonPath("$.items[1].id").value(p.id.toString()));
        owner.client().get(url + "?supplierId=" + s.dairy).andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].id").value(p.id.toString()))
                .andExpect(jsonPath("$.items[0].supplierNames", hasSize(2)))
                .andExpect(jsonPath("$.items[0].statusCounts.AWAITING_CONFIRMATION").value(1))
                .andExpect(jsonPath("$.items[0].total.amount").exists());
        owner.client().get(url + "?status=AWAITING_CONFIRMATION&branchId=" + branch).andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].id").value(p.id.toString()));
        owner.client().get(url + "?from=2099-01-01").andExpect(jsonPath("$.items", hasSize(0)));
        owner.client().get(url + "?sort=totalAmount").andExpect(status().isBadRequest());
        owner.client().get(url + "?page=0&size=1&sort=createdAt,asc").andExpect(jsonPath("$.items[0].id").value(p.id.toString()))
                .andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test
    void aRequestAboutAnOpenItemHasNoPriceAndNeedsAPublishedSupplier() throws Exception {
        UUID supplier = supplier("Спросить");
        UUID cart = readyCart(List.of(item(milk, "3", "L"), m("kind", "CUSTOM", "name", "Сироп фундук", "note", "без красителей",
                "quantity", m("value", "3", "unit", "L"))));
        UUID custom = UUID.fromString(one(body(owner.client().get(cartUrl(cart))), "$.items[?(@.kind=='CUSTOM')].id"));
        String url = cartUrl(cart) + "/items/" + custom + "/request-text?supplierId=";

        owner.client().get(url + supplier).andExpect(status().isOk()).andExpect(jsonPath("$.itemId").value(custom.toString()))
                .andExpect(jsonPath("$.supplier.id").value(supplier.toString()))
                .andExpect(jsonPath("$.requestText").value(containsString("Сироп фундук")))
                .andExpect(jsonPath("$.requestText").value(containsString("без красителей")))
                .andExpect(jsonPath("$.requestText").value(containsString("3 л")));
        UUID hidden = insertSupplier(false, "Скрытый");
        owner.client().get(url + hidden).andExpect(status().isNotFound());
        owner.client().get(url + UUID.randomUUID()).andExpect(status().isNotFound());
        owner.client().get(cartUrl(cart) + "/items/" + UUID.randomUUID() + "/request-text?supplierId=" + supplier).andExpect(status().isNotFound());
    }

    @Test
    void theListOfNeedsCountsOpenItemsOfAFreshCalculation() throws Exception {
        UUID supplier = supplier("Открытые");
        terms(supplier, "FREE", null, 1, "NONE", null);
        offer(supplier, milk, 1, "1", "L", "700", "CONFIRMED");
        UUID cart = readyCart(List.of(item(milk, "10", "L"), m("kind", "CUSTOM", "name", "Особое", "quantity", m("value", "1", "unit", "KG"))));
        owner.client().post(cartUrl(cart) + "/calculations", Map.of("cartVersion", version(cart))).andExpect(status().isCreated());

        owner.client().get("/api/organizations/" + org + "/carts?page=0&size=20&sort=updatedAt,desc")
                .andExpect(jsonPath("$.items[?(@.id=='" + cart + "')].openItemsCount").value(hasItem(1)));
    }

    // ------------------------------------------------------------------------------------------------ isolation, roles

    @Test
    void anotherCafeSeesNothingOfMyPurchases() throws Exception {
        Purchase p = purchase();
        TestUser stranger = registerAndLogin("buy-stranger");
        UUID strangerOrg = createOrganization(stranger, "Other", "CAFE");
        String base = "/api/organizations/" + strangerOrg;

        stranger.client().get(base + "/purchases/" + p.id).andExpect(status().isNotFound());
        stranger.client().get(base + "/purchases").andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(0)));
        stranger.client().send(HttpMethod.PUT, base + "/purchases/" + p.id + "/sub-orders/" + p.sub + "/request-text",
                Map.of("text", "x", "version", 1)).andExpect(status().isNotFound());
        stranger.client().post(base + "/purchases/" + p.id + "/sub-orders/" + p.sub + "/marks", Map.of("type", "SENT", "version", 1))
                .andExpect(status().isNotFound());
        stranger.client().post(base + "/purchases/" + p.id + "/repeat", Map.of()).andExpect(status().isNotFound());
        stranger.client().get(base + "/carts/" + p.cart + "/items/" + UUID.randomUUID() + "/request-text?supplierId=" + UUID.randomUUID())
                .andExpect(status().isNotFound());
        stranger.client().withHeader("Idempotency-Key", UUID.randomUUID().toString())
                .post(base + "/carts/" + p.cart + "/checkout", Map.of("calculationId", UUID.randomUUID(), "variantId", UUID.randomUUID(),
                        "cartVersion", 1)).andExpect(status().isNotFound());
        // through my own path with my purchase's sub-order of nobody's: still not found
        owner.client().get(purchaseUrl(p)).andExpect(status().isOk());
        owner.client().post("/api/organizations/" + org + "/purchases/" + UUID.randomUUID() + "/sub-orders/" + p.sub + "/marks",
                Map.of("type", "SENT", "version", 1)).andExpect(status().isNotFound());
    }

    @Test
    void aMemberReadsButCannotWriteAndAnonymousIsRefused() throws Exception {
        Purchase p = purchase();
        TestUser member = registerAndLogin("buy-member");
        owner.client().post("/api/organizations/" + org + "/members", Map.of("email", member.email(), "role", "MEMBER"))
                .andExpect(status().isCreated());

        member.client().get(purchaseUrl(p)).andExpect(status().isOk());
        member.client().get("/api/organizations/" + org + "/purchases").andExpect(status().isOk());
        member.client().post(subUrl(p) + "/marks", Map.of("type", "SENT", "version", subVersion(p))).andExpect(status().isForbidden());
        member.client().send(HttpMethod.PUT, subUrl(p) + "/request-text", Map.of("text", "x", "version", subVersion(p)))
                .andExpect(status().isForbidden());
        member.client().post(subUrl(p) + "/request-text/reset", null).andExpect(status().isForbidden());
        member.client().post(purchaseUrl(p) + "/repeat", Map.of()).andExpect(status().isForbidden());
        member.client().post(purchaseUrl(p) + "/revise", null).andExpect(status().isForbidden());
        member.client().withHeader("Idempotency-Key", UUID.randomUUID().toString())
                .post(cartUrl(p.cart) + "/checkout", Map.of("calculationId", UUID.randomUUID(), "variantId", UUID.randomUUID(),
                        "cartVersion", 1)).andExpect(status().isForbidden());

        newClient().get(purchaseUrl(p)).andExpect(status().isUnauthorized());
        newClient().get("/api/organizations/" + org + "/purchases").andExpect(status().isUnauthorized());
        newClient().post(subUrl(p) + "/marks", Map.of("type", "SENT", "version", 1)).andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------------------------------------ helpers

    private record Seed(UUID cart, UUID dairy, UUID mill, UUID milkOffer, UUID flourOffer, String dairyName, String millName,
            String milkName, String flourName, String milkProductName) {
    }

    private record Purchase(UUID id, UUID sub, UUID cart) {
    }

    @SuppressWarnings("unchecked")
    private static <T> T one(String body, String path) {
        return (T) ((List<?>) JsonPath.read(body, path)).getFirst();
    }

    private String productName(UUID product) {
        return jdbc.queryForObject("select name_ru from product where id = ?", String.class, product);
    }

    /** Two suppliers with known terms: dairy sells milk, mill sells flour; one need with both items. */
    private Seed twoSuppliers() throws Exception {
        UUID dairy = supplier("Алатау");
        UUID mill = supplier("Мельница");
        terms(dairy, "FIXED", "1500", 1, "NONE", null);
        terms(mill, "FREE", null, 1, "NONE", null);
        milk = insertProduct("Молоко " + UUID.randomUUID(), "L");
        flour = insertProduct("Мука " + UUID.randomUUID(), "KG");
        UUID milkOffer = offer(dairy, milk, 6, "1", "L", "1000", "CONFIRMED");
        UUID flourOffer = offer(mill, flour, 1, "10", "KG", "3000", "CONFIRMED");
        UUID cart = readyCart(List.of(item(milk, "12", "L"), item(flour, "20", "KG")));
        return new Seed(cart, dairy, mill, milkOffer, flourOffer, name(dairy), name(mill), productName(milk), productName(flour), productName(milk));
    }

    private String name(UUID supplier) {
        return jdbc.queryForObject("select name from supplier where id = ?", String.class, supplier);
    }

    private Purchase purchase() throws Exception {
        return purchaseOf(twoSuppliers());
    }

    private Purchase purchaseOf(Seed s) throws Exception {
        String body = body(checkout(s.cart).andExpect(status().isCreated()));
        String dairySub = one(body, "$.subOrders[?(@.supplier.id=='" + s.dairy + "')].id");
        return new Purchase(UUID.fromString(JsonPath.read(body, "$.id")), UUID.fromString(dairySub), s.cart);
    }

    private String purchaseUrl(Purchase p) {
        return "/api/organizations/" + org + "/purchases/" + p.id;
    }

    private String subUrl(Purchase p) {
        return purchaseUrl(p) + "/sub-orders/" + p.sub;
    }

    private long subVersion(Purchase p) throws Exception {
        Number version = one(body(owner.client().get(purchaseUrl(p))), "$.subOrders[?(@.id=='" + p.sub + "')].version");
        return version.longValue();
    }

    private ResultActions mark(Purchase p, String type) throws Exception {
        return owner.client().post(subUrl(p) + "/marks", Map.of("type", type, "version", subVersion(p)));
    }

    private Map<String, Object> checkoutBody(UUID cart) throws Exception {
        long version = version(cart);
        String calculation = body(owner.client().post(cartUrl(cart) + "/calculations", Map.of("cartVersion", version))
                .andExpect(status().isCreated()));
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("calculationId", JsonPath.read(calculation, "$.id"));
        request.put("variantId", JsonPath.read(calculation, "$.variants[0].id"));
        request.put("cartVersion", version);
        return request;
    }

    private ResultActions checkout(UUID cart) throws Exception {
        return post(cartUrl(cart) + "/checkout", checkoutBody(cart));
    }

    private ResultActions post(String uri, Object body) throws Exception {
        ApiClient client = owner.client();
        return uri.endsWith("/checkout") ? client.withHeader("Idempotency-Key", UUID.randomUUID().toString()).post(uri, body)
                : client.post(uri, body);
    }

    private String cartUrl(UUID cart) {
        return "/api/organizations/" + org + "/carts/" + cart;
    }

    private long version(UUID cart) throws Exception {
        Number version = JsonPath.read(body(owner.client().get(cartUrl(cart))), "$.version");
        return version.longValue();
    }

    private UUID firstItem(UUID cart) throws Exception {
        return UUID.fromString(JsonPath.read(body(owner.client().get(cartUrl(cart))), "$.items[0].id"));
    }

    private UUID readyCart(List<Map<String, Object>> items) throws Exception {
        ResultActions created = owner.client().post("/api/organizations/" + org + "/carts", Map.of("branchId", branch));
        created.andExpect(status().isCreated());
        UUID cart = UUID.fromString(JsonPath.read(body(created), "$.id"));
        owner.client().send(HttpMethod.PUT, cartUrl(cart) + "/constraints", m("desiredDeliveryDate", FAR, "supplierMode", "ANY",
                "selectedSupplierIds", List.of(), "excludedSupplierIds", List.of(), "version", version(cart))).andExpect(status().isOk());
        for (Map<String, Object> item : items) {
            Map<String, Object> body = new LinkedHashMap<>(item);
            body.put("cartVersion", version(cart));
            owner.client().post(cartUrl(cart) + "/items", body).andExpect(status().isCreated());
        }
        return cart;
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

    private UUID supplier(String name) {
        return insertSupplier(true, name);
    }

    private UUID insertSupplier(boolean published, String name) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into supplier (id, name, published_at, source_kind, created_at, updated_at, version) "
                + "values (?, ?, " + (published ? "now()" : "null") + ", 'OPERATOR', now(), now(), 0)", id, name + " " + id);
        return id;
    }

    private UUID insertProduct(String nameRu, String baseUnit) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into product (id, category_id, name_ru, base_unit, review_status, created_at, updated_at, version) "
                + "values (?, ?, ?, ?, 'VERIFIED', now(), now(), 0)", id, category, nameRu, baseUnit);
        return id;
    }

    private UUID offer(UUID supplier, UUID product, int innerCount, String content, String unit, String price, String availability) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into offer (id, supplier_id, product_id, title, pack_kind, pack_inner_count, pack_content_value, "
                + "pack_content_unit, price_amount, price_currency, price_per, price_status, availability, status, visibility, "
                + "source_kind, created_at, updated_at, version) values (?, ?, ?, ?, 'BOX', ?, cast(? as numeric), ?, "
                + "cast(? as numeric), 'KZT', 'PACK', 'FROM_SOURCE', ?, 'PUBLISHED', 'PUBLIC', 'SUPPLIER', now(), now(), 0)",
                id, supplier, product, "Предложение " + id, innerCount, content, unit, price, availability);
        return id;
    }

    private void terms(UUID supplier, String costKind, String cost, Integer leadTimeDays, String minKind, String minAmount) {
        jdbc.update("insert into delivery_terms (supplier_id, min_order_kind, min_order_amount, min_order_currency, "
                + "min_order_includes_delivery, source_kind, created_at, updated_at, version) "
                + "values (?, ?, cast(? as numeric), ?, ?, 'OPERATOR', now(), now(), 0)", supplier, minKind, minAmount,
                minAmount == null ? null : "KZT", "AMOUNT".equals(minKind) ? "NO" : "UNKNOWN");
        jdbc.update("insert into delivery_zone_terms (id, supplier_id, zone_id, cost_kind, cost_amount, currency, lead_time_days) "
                + "values (?, ?, ?, ?, cast(? as numeric), ?, ?)", UUID.randomUUID(), supplier, zone, costKind, cost,
                cost == null ? null : "KZT", leadTimeDays);
    }
}
