package kz.optibuy.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

import kz.optibuy.ApiClient.FilePart;
import kz.optibuy.routes.RouteWorld;

/**
 * D-42, {@code docs/api/12-platform-admin.md}: products, offers and suppliers of the catalog for an operator. What the route
 * registry cannot say: the journal, the merge cases, the pictures, the offers of a private price list, the dates of a price.
 */
class AdminCatalogApiTests extends CatalogApiTestSupport {

    private TestUser operator;
    private UUID category;
    private UUID supplier;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        startCafe("admin-catalog-cafe");
        operator = registerAndLogin("admin-catalog-operator");
        jdbc.update("insert into staff_member (user_id, role, created_at) values (?, 'OPERATOR', now())", operator.id());
        category = insertCategory("Категория " + UUID.randomUUID(), "[]");
        supplier = insertSupplier(true);
        token = token();
    }

    private ResultActions post(String path, Object body) throws Exception {
        return operator.client().post(path, body);
    }

    private ResultActions patch(String path, Object body) throws Exception {
        return operator.client().send(HttpMethod.PATCH, path, body);
    }

    private int journal(String action, UUID entity) {
        return jdbc.queryForObject("select count(*) from staff_action where action = ? and entity_id = ? and actor_user_id = ?",
                Integer.class, action, entity, operator.id());
    }

    private String journalDetails(String action, UUID entity) {
        return jdbc.queryForObject("select details::text from staff_action where action = ? and entity_id = ? order by at desc limit 1",
                String.class, action, entity);
    }

    private Map<String, Object> newProduct(String name, Object brand, String unit) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", Map.of("ru", name, "kk", name + " kk"));
        body.put("categoryId", category);
        body.put("brand", brand);
        body.put("baseUnit", unit);
        body.put("description", Map.of("ru", "Описание", "kk", "Сипаттама"));
        return body;
    }

    private UUID create(String name, Object brand, String unit) throws Exception {
        ResultActions created = post("/api/admin/products", newProduct(name, brand, unit)).andExpect(status().isCreated());
        return UUID.fromString(JsonPath.read(body(created), "$.id"));
    }

    // ------------------------------------------------------------------------------------------------ products

    @Test
    void anOperatorCreatesAVerifiedProductTheCafeSeesAndTheJournalKnows() throws Exception {
        ResultActions created = post("/api/admin/products", newProduct("Творог " + token, "Ферма Алатау", "KG"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.reviewStatus").value("VERIFIED"))
                .andExpect(jsonPath("$.brand").value("Ферма Алатау"))
                .andExpect(jsonPath("$.archived").value(false))
                .andExpect(jsonPath("$.version").value(0));
        UUID product = UUID.fromString(JsonPath.read(body(created), "$.id"));

        assertThat(journal("PRODUCT_CREATED", product)).isEqualTo(1);
        get("/products/" + product).andExpect(status().isOk());
        operator.client().get("/api/admin/products/" + product).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(product.toString()));
    }

    @Test
    void theBrandIsPartOfTheCreationAndNullMeansWithoutABrand() throws Exception {
        Map<String, Object> body = newProduct("Соль " + token, null, "KG");
        UUID unbranded = create("Соль " + token, null, "KG");
        assertThat(jdbc.queryForObject("select brand from product where id = ?", String.class, unbranded)).isNull();

        // the same name without a brand is the same product; another brand is another one
        post("/api/admin/products", body).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PRODUCT_ALREADY_EXISTS"));
        create("Соль " + token, "Тузкөл", "KG");

        // a request that does not say anything about the brand is not guessed
        body.remove("brand");
        post("/api/admin/products", body).andExpect(status().isBadRequest());
    }

    @Test
    void aChangeNeedsTheVersionChangesWhatIsSentAndIsJournaled() throws Exception {
        UUID product = create("Сыр " + token, null, "KG");

        patch("/api/admin/products/" + product, Map.of("description", Map.of("ru", "Новое", "kk", "Жаңа"), "version", 5))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));
        patch("/api/admin/products/" + product, Map.of("description", Map.of("ru", "Новое", "kk", "Жаңа"), "version", 0))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.description.ru").value("Новое"));

        assertThat(journal("PRODUCT_UPDATED", product)).isEqualTo(1);
        assertThat(journalDetails("PRODUCT_UPDATED", product)).contains("description");
    }

    @Test
    void aNewBrandIsFollowedByTheOffersBoundToTheProduct() throws Exception {
        UUID product = create("Молоко " + token, null, "L");
        UUID offer = insertLitre(supplier, product, "900.00");

        patch("/api/admin/products/" + product, Map.of("brand", "Простор", "version", 0)).andExpect(status().isOk())
                .andExpect(jsonPath("$.brand").value("Простор"));

        assertThat(jdbc.queryForObject("select brand from offer where id = ?", String.class, offer)).isEqualTo("Простор");
        // the unit of a product with offers does not change
        patch("/api/admin/products/" + product, Map.of("baseUnit", "KG", "version", 1)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PRODUCT_IN_USE"));
        // and the brand cleared: the offers lose it too
        patch("/api/admin/products/" + product, Map.of("brand", "", "version", 1)).andExpect(status().isOk());
    }

    @Test
    void anArchivedProductIsHiddenFromCafesAndRestoredAgain() throws Exception {
        UUID product = create("Кефир " + token, null, "L");
        UUID offer = insertLitre(supplier, product, "700.00");
        get("/products/" + product).andExpect(status().isOk());

        post("/api/admin/products/" + product + "/archive", null).andExpect(status().isOk()).andExpect(jsonPath("$.archived").value(true));
        get("/products/" + product).andExpect(status().isNotFound());
        get("/offers/" + offer).andExpect(status().isNotFound());
        assertThat(journal("PRODUCT_ARCHIVED", product)).isEqualTo(1);
        // an archived product cannot be changed
        patch("/api/admin/products/" + product, Map.of("description", Map.of("ru", "x", "kk", "y"), "version", 0))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ARCHIVED_REFERENCE"));

        post("/api/admin/products/" + product + "/restore", null).andExpect(status().isOk()).andExpect(jsonPath("$.archived").value(false));
        get("/products/" + product).andExpect(status().isOk());
        assertThat(journal("PRODUCT_RESTORED", product)).isEqualTo(1);
    }

    @Test
    void aPictureOfAnOperatorIsLoadedByASignedInCafeAndHasTheRulesOfAProductPicture() throws Exception {
        UUID product = create("Яблоки " + token, null, "KG");

        ResultActions uploaded = post("/api/admin/products/" + product + "/image", new FilePart("file", "photo.png", "image/png", RouteWorld.PNG))
                .andExpect(status().isOk());
        String url = JsonPath.read(body(uploaded), "$.imageUrl");
        assertThat(url).startsWith("/api/files/").endsWith("/content");
        assertThat(jdbc.queryForObject("select image_url from product where id = ?", String.class, product)).isEqualTo(url);
        owner.client().get(url).andExpect(status().isOk());
        assertThat(journal("PRODUCT_UPDATED", product)).isEqualTo(1);

        // the first bytes decide, not the name or the type that the client says
        post("/api/admin/products/" + product + "/image", new FilePart("file", "photo.png", "image/png", "not a picture".getBytes()))
                .andExpect(status().is4xxClientError());
        // and the picture is not another product's
        UUID other = create("Груши " + token, null, "KG");
        assertThat(jdbc.queryForObject("select image_url from product where id = ?", String.class, other)).isNull();
    }

    // ------------------------------------------------------------------------------------------------ merge (D-34, D-42)

    @Test
    void aMergeOfAnotherBrandNeedsTheOperatorToSayItIsMeantAndTheOffersTakeTheBrandOfTheTarget() throws Exception {
        UUID source = create("Сметана " + token + " а", "Простор", "KG");
        UUID target = create("Сметана " + token + " б", "Ферма Алатау", "KG");
        UUID offer = insertOffer(supplier, source, 1, "1", "KG", "900.00", "PACK", "PUBLISHED", null);

        post("/api/admin/products/" + source + "/merge", Map.of("intoProductId", target, "version", 0)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BRAND_MISMATCH"));
        post("/api/admin/products/" + source + "/merge", Map.of("intoProductId", target, "version", 0, "allowBrandMismatch", false))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BRAND_MISMATCH"));
        assertThat(jdbc.queryForObject("select product_id from offer where id = ?", UUID.class, offer)).isEqualTo(source);

        post("/api/admin/products/" + source + "/merge", Map.of("intoProductId", target, "version", 0, "allowBrandMismatch", true))
                .andExpect(status().isOk()).andExpect(jsonPath("$.movedOffers").value(1));
        assertThat(jdbc.queryForObject("select product_id from offer where id = ?", UUID.class, offer)).isEqualTo(target);
        assertThat(jdbc.queryForObject("select brand from offer where id = ?", String.class, offer)).isEqualTo("Ферма Алатау");
        assertThat(journal("PRODUCT_MERGED", source)).isEqualTo(1);
        assertThat(journalDetails("PRODUCT_MERGED", source)).contains("brandMismatchAllowed");
    }

    @Test
    void aMergeOfAnotherUnitIsNeverAllowed() throws Exception {
        UUID source = create("Масло " + token + " а", null, "L");
        UUID target = create("Масло " + token + " б", null, "KG");

        post("/api/admin/products/" + source + "/merge", Map.of("intoProductId", target, "version", 0)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("UNIT_MISMATCH"));
        post("/api/admin/products/" + source + "/merge", Map.of("intoProductId", target, "version", 0, "allowBrandMismatch", true))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("UNIT_MISMATCH"));
        assertThat(jdbc.queryForObject("select archived from product where id = ?", Boolean.class, source)).isFalse();
    }

    @Test
    void theTargetStopsBeingATestProductWhenTheSourceIsARealOne() throws Exception {
        UUID source = create("Рис " + token + " а", null, "KG");
        UUID target = create("Рис " + token + " б", null, "KG");
        jdbc.update("update product set is_demo = true where id = ?", target);

        post("/api/admin/products/" + source + "/merge", Map.of("intoProductId", target, "version", 0)).andExpect(status().isOk());

        assertThat(jdbc.queryForObject("select is_demo from product where id = ?", Boolean.class, target)).isFalse();

        // a test product merged into a test product stays a test one; a real one merged into a test one is the case above
        UUID demoSource = create("Чай " + token + " а", null, "KG");
        UUID demoTarget = create("Чай " + token + " б", null, "KG");
        jdbc.update("update product set is_demo = true where id in (?, ?)", demoSource, demoTarget);
        post("/api/admin/products/" + demoSource + "/merge", Map.of("intoProductId", demoTarget, "version", 0)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select is_demo from product where id = ?", Boolean.class, demoTarget)).isTrue();

        // the database is shared: no demo row stays for the test of the demo base
        jdbc.update("update product set is_demo = false where id in (?, ?)", demoSource, demoTarget);
    }

    @Test
    void verifyIsJournaled() throws Exception {
        UUID product = insertProduct(category, "Мука " + token, "KG", "UNREVIEWED", supplier);

        post("/api/admin/products/" + product + "/verify", null).andExpect(status().isOk());

        assertThat(journal("PRODUCT_VERIFIED", product)).isEqualTo(1);
    }

    // ------------------------------------------------------------------------------------------------ offers

    @Test
    void theListHoldsPublicOffersOnlyAndAPrivateOneIsNotFound() throws Exception {
        UUID product = create("Сок " + token, null, "L");
        UUID publicOffer = insertLitre(supplier, product, "500.00");
        UUID privateOffer = insertOffer(supplier, product, 1, "1", "L", "450.00", "PACK", "PUBLISHED", org);

        String list = body(operator.client().get("/api/admin/offers?productId=" + product + "&size=50").andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1))));
        assertThat((List<String>) JsonPath.read(list, "$.items[*].id")).containsExactly(publicOffer.toString());

        operator.client().get("/api/admin/offers/" + publicOffer).andExpect(status().isOk());
        operator.client().get("/api/admin/offers/" + privateOffer).andExpect(status().isNotFound());
        patch("/api/admin/offers/" + privateOffer, Map.of("title", "Взлом", "version", 0)).andExpect(status().isNotFound());
        post("/api/admin/offers/" + privateOffer + "/archive", null).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("select status from offer where id = ?", String.class, privateOffer)).isEqualTo("PUBLISHED");
    }

    @Test
    void aNewPriceHasADateAndAStatusAndANewAvailabilityHasADate() throws Exception {
        UUID product = create("Вода " + token, null, "L");
        UUID offer = insertOffer(supplier, product, 1, "1", "L", null, "PACK", "PUBLISHED", null);
        assertThat(jdbc.queryForObject("select price_updated_at is null and price_status = 'UNKNOWN' from offer where id = ?", Boolean.class, offer))
                .isTrue();

        patch("/api/admin/offers/" + offer, Map.of("price", Map.of("amount", "1250.50", "currency", "KZT"), "version", 0))
                .andExpect(status().isOk());

        Map<String, Object> row = jdbc.queryForMap("select price_amount, price_status, price_updated_at, availability, availability_updated_at "
                + "from offer where id = ?", offer);
        assertThat((BigDecimal) row.get("price_amount")).isEqualByComparingTo("1250.50");
        assertThat(row.get("price_status")).isEqualTo("CONFIRMED_BY_SUPPLIER");
        assertThat(row.get("price_updated_at")).isNotNull();
        assertThat(row.get("availability_updated_at")).isNull();

        patch("/api/admin/offers/" + offer, Map.of("availability", "CONFIRMED", "version", 1)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select availability = 'CONFIRMED' and availability_updated_at is not null from offer where id = ?",
                Boolean.class, offer)).isTrue();
        assertThat(journal("OFFER_UPDATED", offer)).isEqualTo(2);
        // the journal names what changed, not the contacts of anybody
        assertThat(journalDetails("OFFER_UPDATED", offer)).contains("availability").doesNotContain("@");

        patch("/api/admin/offers/" + offer, Map.of("price", Map.of("amount", "-1", "currency", "KZT"), "version", 2))
                .andExpect(status().isBadRequest());
        patch("/api/admin/offers/" + offer, Map.of("price", Map.of("amount", "10", "currency", "USD"), "version", 2))
                .andExpect(status().isBadRequest());
    }

    @Test
    void anOfferIsArchivedAndPublishedAgainWithTheJournal() throws Exception {
        UUID product = create("Сахар " + token, null, "KG");
        UUID offer = insertOffer(supplier, product, 1, "1", "KG", "300.00", "PACK", "PUBLISHED", null);

        post("/api/admin/offers/" + offer + "/archive", null).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select status from offer where id = ?", String.class, offer)).isEqualTo("ARCHIVED");
        get("/offers/" + offer).andExpect(status().isNotFound());
        post("/api/admin/offers/" + offer + "/publish", null).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select status from offer where id = ?", String.class, offer)).isEqualTo("PUBLISHED");

        assertThat(journal("OFFER_ARCHIVED", offer)).isEqualTo(1);
        assertThat(journal("OFFER_PUBLISHED", offer)).isEqualTo(1);
    }

    // ------------------------------------------------------------------------------------------------ suppliers

    @Test
    void anOperatorEditsHidesAndPublishesASupplierWhoseCafesFollow() throws Exception {
        UUID managed = insertSupplier("Поставщик " + token, true);
        jdbc.update("update supplier set verification_status = 'VERIFIED' where id = ?", managed);
        UUID product = create("Хлеб " + token, null, "KG");
        insertOffer(managed, product, 1, "1", "KG", "200.00", "PACK", "PUBLISHED", null);
        get("/suppliers/" + managed).andExpect(status().isOk());

        operator.client().get("/api/admin/suppliers?q=" + token).andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(1)));
        patch("/api/admin/suppliers/" + managed, Map.of("legalName", "ТОО Тест", "bin", "123456789012", "version", 0))
                .andExpect(status().isOk()).andExpect(jsonPath("$.legalName").value("ТОО Тест")).andExpect(jsonPath("$.version").value(1));
        patch("/api/admin/suppliers/" + managed, Map.of("bin", "123", "version", 1)).andExpect(status().isBadRequest());
        patch("/api/admin/suppliers/" + managed, Map.of("legalName", "x", "version", 0)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));
        assertThat(journal("SUPPLIER_UPDATED", managed)).isEqualTo(1);
        assertThat(journalDetails("SUPPLIER_UPDATED", managed)).contains("legalName").doesNotContain("ТОО Тест");

        post("/api/admin/suppliers/" + managed + "/hide", null).andExpect(status().isOk()).andExpect(jsonPath("$.publishedAt").doesNotExist());
        get("/suppliers/" + managed).andExpect(status().isNotFound());
        assertThat(journal("SUPPLIER_HIDDEN", managed)).isEqualTo(1);

        post("/api/admin/suppliers/" + managed + "/publish", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.verificationStatus").value("VERIFIED"));
        get("/suppliers/" + managed).andExpect(status().isOk());
        assertThat(journal("SUPPLIER_PUBLISHED", managed)).isEqualTo(1);
    }

    // ------------------------------------------------------------------------------------------------ who may

    @Test
    void anybodyWhoIsNotStaffGetsA404AndAVisitorA401() throws Exception {
        UUID product = create("Перец " + token, null, "KG");
        for (String path : List.of("/api/admin/products/" + product, "/api/admin/offers", "/api/admin/suppliers/" + supplier)) {
            owner.client().get(path).andExpect(status().isNotFound());
            newClient().get(path).andExpect(status().isUnauthorized());
        }
        owner.client().post("/api/admin/products", newProduct("Чужой " + token, null, "KG")).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("select count(*) from product where name_ru = ?", Integer.class, "Чужой " + token)).isZero();
    }
}
