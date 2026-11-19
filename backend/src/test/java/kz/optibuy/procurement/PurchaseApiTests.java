package kz.optibuy.procurement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

import kz.optibuy.IntegrationTestSupport.TestUser;

/**
 * Purchases, saved baskets, repeat and the requests to suppliers (D-33; F-HIS-01..05, F-REQ-03..07; C-04, C-10, C-11, T-03,
 * T-04). A purchase made before D-33 stays readable as {@code LEGACY}, and its marks and texts work as before.
 */
class PurchaseApiTests extends CartTestSupport {

    private UUID dairy;
    private UUID milkOffer;
    private UUID flourOffer;

    /** Dairy sells milk and flour, both in stock. */
    private void shelf() {
        dairy = supplier("Алатау");
        terms(dairy, "FIXED", "1500", "NONE", null);
        milkOffer = bottle(dairy, product("Молоко"), "500");
        flourOffer = bottle(dairy, product("Мука"), "700");
    }

    private String purchase() throws Exception {
        shelf();
        return purchaseFromTheCart(Map.of(milkOffer, "4", flourOffer, "2"));
    }

    private String purchaseFromTheCart(Map<UUID, String> lines) throws Exception {
        for (Map.Entry<UUID, String> line : lines.entrySet()) {
            put(line.getKey(), line.getValue()).andExpect(status().isOk());
        }
        return body(checkoutAsIs().andExpect(status().isCreated()));
    }

    private String purchaseUrl(String purchase) {
        return "/api/organizations/" + org + "/purchases/" + JsonPath.read(purchase, "$.id");
    }

    private String subUrl(String purchase) {
        return purchaseUrl(purchase) + "/sub-orders/" + JsonPath.read(purchase, "$.subOrders[0].id");
    }

    private long subVersion(String purchase) throws Exception {
        Number version = JsonPath.read(body(owner.client().get(purchaseUrl(purchase)).andExpect(status().isOk())), "$.subOrders[0].version");
        return version.longValue();
    }

    private ResultActions mark(String purchase, String type) throws Exception {
        return owner.client().post(subUrl(purchase) + "/marks", Map.of("type", type, "version", subVersion(purchase)));
    }

    // ------------------------------------------------------------------------------------------------ reading

    @Test
    void aPurchaseCarriesItsPlanTotalsAndNewLines() throws Exception {
        String purchase = purchase();

        owner.client().get(purchaseUrl(purchase)).andExpect(status().isOk())
                .andExpect(jsonPath("$.plan").value("AS_IS"))
                .andExpect(jsonPath("$.saved").value(nullValue()))
                .andExpect(jsonPath("$.totals.goodsKnown.amount").value("3400.00"))
                .andExpect(jsonPath("$.totals.deliveryKnown.amount").value("1500.00"))
                .andExpect(jsonPath("$.totals.total.amount").value("4900.00"))
                .andExpect(jsonPath("$.subOrders[0].lines", hasSize(2)))
                .andExpect(jsonPath("$.subOrders[0].lines[0].legacy").doesNotExist())
                .andExpect(jsonPath("$.subOrders[0].lines[0].saleUnit.kind").value("PACK"))
                .andExpect(jsonPath("$.subOrders[0].lines[0].offerId").isNotEmpty())
                .andExpect(jsonPath("$.cartId").isNotEmpty());
    }

    @Test
    void theHistoryListsPurchasesWithTheNumberOfLinesAndOnlyOfThisCafe() throws Exception {
        purchase();
        TestUser other = registerAndLogin("history-other");
        UUID otherOrg = createOrganization(other, "Other", "CAFE");

        owner.client().get("/api/organizations/" + org + "/purchases?page=0&size=20&sort=createdAt,desc").andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].linesCount").value(2))
                .andExpect(jsonPath("$.items[0].saved").value(nullValue()))
                .andExpect(jsonPath("$.items[0].total.amount").value("4900.00"))
                .andExpect(jsonPath("$.items[0].supplierNames", hasSize(1)));
        other.client().get("/api/organizations/" + otherOrg + "/purchases").andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(0)));
    }

    @Test
    void aPurchaseOfAnotherCafeIsNotFound() throws Exception {
        String purchase = purchase();
        TestUser other = registerAndLogin("purchase-other");
        UUID otherOrg = createOrganization(other, "Other", "CAFE");
        String id = JsonPath.read(purchase, "$.id");

        other.client().get("/api/organizations/" + otherOrg + "/purchases/" + id).andExpect(status().isNotFound());
        other.client().send(HttpMethod.PUT, "/api/organizations/" + otherOrg + "/purchases/" + id + "/saved", Map.of("title", "Моя"))
                .andExpect(status().isNotFound());
        other.client().post("/api/organizations/" + otherOrg + "/purchases/" + id + "/repeat", Map.of()).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("select count(*) from purchase where saved_at is not null and organization_id = ?", Long.class, org)).isZero();
    }

    // ------------------------------------------------------------------------------------------------ saved baskets

    @Test
    void aPurchaseIsSavedRenamedAndTakenOutAgain() throws Exception {
        String purchase = purchase();
        String url = purchaseUrl(purchase) + "/saved";

        owner.client().send(HttpMethod.PUT, url, Map.of("title", "  Закупка на неделю  ")).andExpect(status().isOk())
                .andExpect(jsonPath("$.saved.title").value("Закупка на неделю"))
                .andExpect(jsonPath("$.saved.savedAt").isNotEmpty())
                .andExpect(jsonPath("$.saved.savedBy.id").value(owner.id().toString()));
        owner.client().send(HttpMethod.PUT, url, Map.of("title", "Новое название")).andExpect(status().isOk())
                .andExpect(jsonPath("$.saved.title").value("Новое название"));
        owner.client().delete(url).andExpect(status().isOk()).andExpect(jsonPath("$.saved").value(nullValue()));
        owner.client().delete(url).andExpect(status().isOk());
        owner.client().get(purchaseUrl(purchase)).andExpect(status().isOk());
    }

    @Test
    void aTitleIsOneToEightyCharactersAfterTrimming() throws Exception {
        String url = purchaseUrl(purchase()) + "/saved";

        for (String bad : new String[] {"", "   ", "x".repeat(81)}) {
            owner.client().send(HttpMethod.PUT, url, Map.of("title", bad)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED")).andExpect(jsonPath("$.errors[0].field").value("title"));
        }
        owner.client().send(HttpMethod.PUT, url, Map.of("title", "x".repeat(80))).andExpect(status().isOk());
    }

    @Test
    void savedBasketsAreListedByTitleNewestSavedFirst() throws Exception {
        shelf();
        String first = purchaseFromTheCart(Map.of(milkOffer, "1"));
        String second = purchaseFromTheCart(Map.of(flourOffer, "1"));
        String third = purchaseFromTheCart(Map.of(milkOffer, "2"));
        owner.client().send(HttpMethod.PUT, purchaseUrl(first) + "/saved", Map.of("title", "Утренняя ЗАКУПКА")).andExpect(status().isOk());
        owner.client().send(HttpMethod.PUT, purchaseUrl(second) + "/saved", Map.of("title", "Вечерняя")).andExpect(status().isOk());
        assertThat(third).isNotBlank();
        String list = "/api/organizations/" + org + "/purchases?saved=true&page=0&size=20&sort=savedAt,desc";

        owner.client().get(list).andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[*].saved.title", contains("Вечерняя", "Утренняя ЗАКУПКА")));
        owner.client().get("/api/organizations/" + org + "/purchases?saved=true&q=закупка&sort=savedAt,desc").andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1))).andExpect(jsonPath("$.items[0].saved.title").value("Утренняя ЗАКУПКА"));
        owner.client().get("/api/organizations/" + org + "/purchases?saved=true&q=%25").andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(0)));
        owner.client().get("/api/organizations/" + org + "/purchases").andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(3)));
        owner.client().get("/api/organizations/" + org + "/purchases?sort=title,asc").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_SORT"));
    }

    @Test
    void anAnalystCannotSave() throws Exception {
        String purchase = purchase();
        TestUser analyst = registerAndLogin("saved-analyst");
        owner.client().post("/api/organizations/" + org + "/members", Map.of("email", analyst.email(), "role", "MEMBER"))
                .andExpect(status().isCreated());

        analyst.client().send(HttpMethod.PUT, purchaseUrl(purchase) + "/saved", Map.of("title", "Нельзя")).andExpect(status().isForbidden());
        analyst.client().get(purchaseUrl(purchase)).andExpect(status().isOk());
    }

    // ------------------------------------------------------------------------------------------------ repeat

    @Test
    void repeatPutsTheLinesIntoTheActiveCartAtTheCurrentPrices() throws Exception {
        String purchase = purchase();
        jdbc.update("update offer set price_amount = 600 where id = ?", milkOffer);
        put(flourOffer, "9").andExpect(status().isOk());

        owner.client().post(purchaseUrl(purchase) + "/repeat", Map.of()).andExpect(status().isOk())
                .andExpect(jsonPath("$.added").value(2))
                .andExpect(jsonPath("$.skipped", hasSize(0)))
                .andExpect(jsonPath("$.cart.lines", hasSize(2)))
                .andExpect(jsonPath("$.cart.lines[?(@.offerId=='" + milkOffer + "')].unitPrice.amount").value("600.00"))
                .andExpect(jsonPath("$.cart.lines[?(@.offerId=='" + milkOffer + "')].quantity").value("4"))
                .andExpect(jsonPath("$.cart.lines[?(@.offerId=='" + flourOffer + "')].quantity").value("2"));
        getCart().andExpect(jsonPath("$.lines", hasSize(2)));
    }

    @Test
    void repeatSkipsWhatIsNotAvailableAnymoreAndSaysWhy() throws Exception {
        String purchase = purchase();
        jdbc.update("update offer set availability = 'ABSENT' where id = ?", flourOffer);

        owner.client().post(purchaseUrl(purchase) + "/repeat", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.added").value(1))
                .andExpect(jsonPath("$.skipped", hasSize(1)))
                .andExpect(jsonPath("$.skipped[0].reason").value("UNAVAILABLE"))
                .andExpect(jsonPath("$.skipped[0].name").isNotEmpty())
                .andExpect(jsonPath("$.cart.lines", hasSize(1)));
    }

    @Test
    void repeatCanTargetAnotherBranchButNotAnArchivedOne() throws Exception {
        String purchase = purchase();
        UUID second = branchIn(owner, org, "Второй", zone);

        owner.client().post(purchaseUrl(purchase) + "/repeat", Map.of("branchId", second)).andExpect(status().isOk())
                .andExpect(jsonPath("$.cart.branch.id").value(second.toString())).andExpect(jsonPath("$.added").value(2));
        owner.client().post("/api/organizations/" + org + "/branches/" + second + "/archive", null).andExpect(status().isOk());
        owner.client().post(purchaseUrl(purchase) + "/repeat", Map.of("branchId", second)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BRANCH_ARCHIVED"));
        owner.client().post(purchaseUrl(purchase) + "/repeat", Map.of("branchId", UUID.randomUUID())).andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------------------------------------------ marks and texts

    @Test
    void marksFollowTheTransitionsAndAreTheUsersOwn() throws Exception {
        String purchase = purchase();

        mark(purchase, "CONFIRMED").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_TRANSITION"));
        mark(purchase, "SENT").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("AWAITING_CONFIRMATION"))
                .andExpect(jsonPath("$.events[1].markedByUser").value(true));
        mark(purchase, "CONFIRMED").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONFIRMED_BY_USER"));
        mark(purchase, "DECLINED").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DECLINED_BY_USER"));
        mark(purchase, "SENT").andExpect(status().isConflict());
        owner.client().get(purchaseUrl(purchase)).andExpect(jsonPath("$.statusCounts.DECLINED_BY_USER").value(1));
    }

    @Test
    void aChangeNeedsNewTermsAndKeepsTheOldOnes() throws Exception {
        String purchase = purchase();
        mark(purchase, "SENT").andExpect(status().isOk());
        String current = body(owner.client().get(purchaseUrl(purchase)));
        String lineId = JsonPath.read(current, "$.subOrders[0].lines[0].id");
        String oldPrice = JsonPath.read(current, "$.subOrders[0].lines[0].unitPrice.amount");
        String oldQuantity = JsonPath.read(current, "$.subOrders[0].lines[0].quantity");

        mark(purchase, "CHANGED").andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("newTerms"));
        owner.client().post(subUrl(purchase) + "/marks", Map.of("type", "CHANGED", "version", subVersion(purchase), "newTerms",
                Map.of("lines", List.of(Map.of("lineId", lineId, "unitPrice", Map.of("amount", "550.00", "currency", "KZT"), "quantity", "5"))))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CHANGED_BY_USER"))
                .andExpect(jsonPath("$.termsChanged").value(true))
                .andExpect(jsonPath("$.events[2].previousTerms.lines[0].unitPrice.amount").value(oldPrice))
                .andExpect(jsonPath("$.events[2].previousTerms.lines[0].quantity").value(oldQuantity))
                .andExpect(jsonPath("$.events[2].newTerms.lines[0].quantity").value("5"))
                .andExpect(jsonPath("$.events[2].newTerms.lines[0].unitPrice.amount").value("550.00"));
        owner.client().get(purchaseUrl(purchase)).andExpect(jsonPath("$.needsRecalculation").value(true));
    }

    private ResultActions change(String purchase, Map<String, Object> line) throws Exception {
        return owner.client().post(subUrl(purchase) + "/marks", Map.of("type", "CHANGED", "version", subVersion(purchase),
                "newTerms", Map.of("lines", List.of(line))));
    }

    @Test
    void aChangedQuantityOfAPackLineIsAWholeNumberAndPacksAreRefused() throws Exception {
        String purchase = purchase();
        mark(purchase, "SENT").andExpect(status().isOk());
        String lineId = JsonPath.read(purchase, "$.subOrders[0].lines[0].id");

        change(purchase, Map.of("lineId", lineId, "quantity", "2.5")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("newTerms.lines[0].quantity"));
        change(purchase, Map.of("lineId", lineId, "quantity", "0")).andExpect(status().isBadRequest());
        change(purchase, Map.of("lineId", lineId, "packs", 3)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("newTerms.lines[0].packs"));
        change(purchase, Map.of("lineId", lineId, "price", Map.of("amount", Map.of("amount", "550.00", "currency", "KZT"), "per", "PACK")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("newTerms.lines[0].price"));
        change(purchase, Map.of("lineId", lineId, "quantity", "6")).andExpect(status().isOk())
                .andExpect(jsonPath("$.events[2].newTerms.lines[0].quantity").value("6"));
    }

    @Test
    void aChangedQuantityOfAWeighedLineIsDecimalOnTheStep() throws Exception {
        UUID supplier = supplier("Весовой");
        terms(supplier, "FIXED", "1500", "NONE", null);
        UUID offer = byWeight(supplier, product("Сыр"), "1200");
        String purchase = purchaseFromTheCart(Map.of(offer, "2.5"));
        mark(purchase, "SENT").andExpect(status().isOk());
        String lineId = JsonPath.read(purchase, "$.subOrders[0].lines[0].id");

        change(purchase, Map.of("lineId", lineId, "quantity", "3.25")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("newTerms.lines[0].quantity"));
        change(purchase, Map.of("lineId", lineId, "quantity", "0.5")).andExpect(status().isBadRequest());
        change(purchase, Map.of("lineId", lineId, "quantity", "3.5", "unitPrice", Map.of("amount", "1300.00", "currency", "KZT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.events[2].previousTerms.lines[0].quantity").value("2.5"))
                .andExpect(jsonPath("$.events[2].newTerms.lines[0].quantity").value("3.5"))
                .andExpect(jsonPath("$.events[2].newTerms.lines[0].unitPrice.amount").value("1300.00"));
    }

    @Test
    void theRequestTextCanBeEditedAndResetAndNothingIsSent() throws Exception {
        String purchase = purchase();
        String original = JsonPath.read(purchase, "$.subOrders[0].requestText");

        owner.client().send(HttpMethod.PUT, subUrl(purchase) + "/request-text",
                Map.of("text", "Здравствуйте! Нужна доставка до обеда.", "version", subVersion(purchase))).andExpect(status().isOk())
                .andExpect(jsonPath("$.requestTextEdited").value(true)).andExpect(jsonPath("$.status").value("PREPARED"));
        owner.client().post(subUrl(purchase) + "/request-text/reset", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.requestTextEdited").value(false)).andExpect(jsonPath("$.requestText").value(original));
    }

    // ------------------------------------------------------------------------------------------------ before D-33

    /** A purchase as it was made by the calculation of variants: lines with {@code itemId}, {@code packs}, no offer. */
    private UUID legacyPurchase(UUID supplier) {
        UUID cart = UUID.randomUUID();
        UUID purchase = UUID.randomUUID();
        UUID sub = UUID.randomUUID();
        jdbc.update("insert into cart (id, organization_id, branch_id, status, created_by, created_at, updated_at, version) "
                + "values (?, ?, ?, 'CHECKED_OUT', ?, now(), now(), 3)", cart, org, branch, owner.id());
        jdbc.update("insert into purchase (id, organization_id, cart_id, branch_id, branch_snapshot, desired_delivery_date, "
                + "variant_snapshot, created_by, created_at) values (?, ?, ?, ?, cast(? as jsonb), '2026-11-17', cast(? as jsonb), ?, now())",
                purchase, org, cart, branch,
                "{\"id\":\"" + branch + "\",\"name\":\"Филиал\",\"address\":{\"city\":\"ALMATY\",\"street\":\"ул. Абая\",\"building\":\"10\","
                        + "\"unit\":null,\"comment\":null,\"location\":null}}",
                "{\"strategies\":[\"LOWEST_CONFIRMED_TOTAL\"],\"preliminary\":false,\"totals\":{\"goodsKnown\":{\"amount\":\"14400.00\","
                        + "\"currency\":\"KZT\"},\"deliveryKnown\":{\"amount\":\"1500.00\",\"currency\":\"KZT\"},\"total\":{\"amount\":"
                        + "\"15900.00\",\"currency\":\"KZT\"},\"overbuyCost\":null}}", owner.id());
        jdbc.update("insert into sub_order (id, purchase_id, supplier_id, supplier_snapshot, lines, goods_total_amount, goods_total_currency, "
                + "delivery, minimum_order, total_amount, total_currency, open_questions, status, generated_request_text, request_text, "
                + "created_at, updated_at, version) values (?, ?, ?, cast(? as jsonb), cast(? as jsonb), 14400, 'KZT', "
                + "cast('{\"kind\":\"KNOWN\",\"cost\":{\"amount\":\"1500.00\",\"currency\":\"KZT\"}}' as jsonb), "
                + "cast('{\"rule\":{\"kind\":\"NONE\"},\"met\":\"YES\"}' as jsonb), 15900, 'KZT', '[]', 'PREPARED', 'Старый текст', "
                + "'Старый текст', now(), now(), 1)", sub, purchase, supplier,
                "{\"supplier\":{\"id\":\"" + supplier + "\",\"name\":\"Старый поставщик\",\"verificationStatus\":\"VERIFIED\",\"managed\":true,"
                        + "\"isMySupplier\":false,\"isPrivateRecord\":false},\"contacts\":[]}",
                "[{\"id\":\"" + UUID.randomUUID() + "\",\"itemId\":\"" + UUID.randomUUID() + "\",\"name\":\"Молоко 3,2 %\","
                        + "\"pack\":{\"kind\":\"CRATE\",\"innerCount\":10,\"content\":{\"value\":\"1\",\"unit\":\"L\"},\"label\":\"ящик 10 × 1 л\"},"
                        + "\"packs\":2,\"purchasedQuantity\":{\"value\":\"20\",\"unit\":\"L\"},\"neededQuantity\":{\"value\":\"20\",\"unit\":\"L\"},"
                        + "\"overbuy\":null,\"price\":{\"amount\":{\"amount\":\"7200.00\",\"currency\":\"KZT\"},\"per\":\"PACK\"},"
                        + "\"lineTotal\":{\"amount\":\"14400.00\",\"currency\":\"KZT\"},\"match\":{\"status\":\"EXACT\",\"differences\":[]}}]");
        jdbc.update("insert into sub_order_event (id, sub_order_id, type, at, by_user_id) values (?, ?, 'CREATED', now(), ?)",
                UUID.randomUUID(), sub, owner.id());
        return purchase;
    }

    @Test
    void aPurchaseFromBeforeD33IsReadableAsLegacyAndItsMarksStillWork() throws Exception {
        UUID supplier = supplier("Старый");
        UUID legacy = legacyPurchase(supplier);
        String url = "/api/organizations/" + org + "/purchases/" + legacy;

        String body = body(owner.client().get(url).andExpect(status().isOk())
                .andExpect(jsonPath("$.plan").value("LEGACY"))
                .andExpect(jsonPath("$.saved").value(nullValue()))
                .andExpect(jsonPath("$.totals.goodsKnown.amount").value("14400.00"))
                .andExpect(jsonPath("$.totals.total.amount").value("15900.00"))
                .andExpect(jsonPath("$.subOrders[0].lines[0].legacy").value(true))
                .andExpect(jsonPath("$.subOrders[0].lines[0].packs").value(2))
                .andExpect(jsonPath("$.subOrders[0].lines[0].itemId").isNotEmpty())
                .andExpect(jsonPath("$.totals.overbuyCost").doesNotExist()));

        long version = ((Number) JsonPath.read(body, "$.subOrders[0].version")).longValue();
        String subUrl = url + "/sub-orders/" + JsonPath.read(body, "$.subOrders[0].id");
        String legacyLine = JsonPath.read(body, "$.subOrders[0].lines[0].id");
        owner.client().post(subUrl + "/marks", Map.of("type", "CHANGED", "version", version, "newTerms",
                Map.of("lines", List.of(Map.of("lineId", legacyLine, "quantity", "3"))))).andExpect(status().isBadRequest());
        owner.client().post(subUrl + "/marks", Map.of("type", "SENT", "version", version)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AWAITING_CONFIRMATION"));
        owner.client().get("/api/organizations/" + org + "/purchases?page=0&size=20&sort=createdAt,desc").andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].linesCount").value(1)).andExpect(jsonPath("$.items[0].total.amount").value("15900.00"));
        owner.client().send(HttpMethod.PUT, url + "/saved", Map.of("title", "Старая закупка")).andExpect(status().isOk())
                .andExpect(jsonPath("$.plan").value("LEGACY"));
    }

    @Test
    void repeatingAPurchaseFromBeforeD33SkipsItsLinesAsLegacy() throws Exception {
        UUID legacy = legacyPurchase(supplier("Старый"));

        owner.client().post("/api/organizations/" + org + "/purchases/" + legacy + "/repeat", Map.of()).andExpect(status().isOk())
                .andExpect(jsonPath("$.added").value(0))
                .andExpect(jsonPath("$.skipped", hasSize(1)))
                .andExpect(jsonPath("$.skipped[0].reason").value("LEGACY_LINE"))
                .andExpect(jsonPath("$.skipped[0].name").value("Молоко 3,2 %"))
                .andExpect(jsonPath("$.cart.id").value(nullValue()));
    }
}
