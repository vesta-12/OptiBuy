package kz.optibuy.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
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

import kz.optibuy.ApiClient.FilePart;
import kz.optibuy.IntegrationTestSupport;
import kz.optibuy.routes.RouteWorld;

/**
 * The products in the supplier cabinet (D-32, F-SUP-04): the search before adding an offer, a new product with its picture,
 * the article that the server makes for an offer, and what a café sees of all this (nothing, until an operator decides).
 */
class SupplierProductsApiTests extends IntegrationTestSupport {

    private TestUser owner;
    private UUID org;
    private UUID category;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        owner = registerAndLogin("products-owner");
        org = createOrganization(owner, "Поставщик " + UUID.randomUUID(), "SUPPLIER");
        category = insertCategory(null, "c-" + UUID.randomUUID(), "Категория " + UUID.randomUUID(), null, 0, "[]", false);
        token = "zq" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    }

    // ------------------------------------------------------------------------------------------------ search

    @Test
    void theSearchSeesVerifiedProductsAndOnlyTheOwnUnreviewedOnes() throws Exception {
        UUID mine = ownSupplier();
        UUID other = insertSupplier();
        UUID verified = insertProduct("Сметана " + token + " проверенная", "VERIFIED", null, false, category);
        UUID own = insertProduct("Сметана " + token + " моя", "UNREVIEWED", mine, false, category);
        insertProduct("Сметана " + token + " чужая", "UNREVIEWED", other, false, category);
        insertProduct("Сметана " + token + " архивная", "VERIFIED", null, true, category);

        search("q=" + token).andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[*].id", containsInAnyOrder(verified.toString(), own.toString())));
        search("q=" + token + "&categoryId=" + UUID.randomUUID()).andExpect(jsonPath("$", hasSize(0)));
        search("q=" + token + "&categoryId=" + category).andExpect(jsonPath("$", hasSize(2)));
        search("q=" + token + "&size=1").andExpect(jsonPath("$", hasSize(1)));
        search("q=" + token + "&size=500").andExpect(jsonPath("$", hasSize(2)));
    }

    @Test
    void aSearchResultHasWhatTheScreenNeeds() throws Exception {
        UUID product = insertProduct("Йогурт " + token, "VERIFIED", null, false, category);
        jdbc.update("update product set brand = 'Алма', image_url = '/api/files/x/content', name_kk = 'Йогурт қазақша' where id = ?", product);

        search("q=" + token).andExpect(jsonPath("$[0].id").value(product.toString()))
                .andExpect(jsonPath("$[0].name").value("Йогурт " + token))
                .andExpect(jsonPath("$[0].brand").value("Алма"))
                .andExpect(jsonPath("$[0].categoryId").value(category.toString()))
                .andExpect(jsonPath("$[0].baseUnit").value("KG"))
                .andExpect(jsonPath("$[0].imageUrl").value("/api/files/x/content"))
                .andExpect(jsonPath("$[0].reviewStatus").value("VERIFIED"));
        // the language of the request decides the name
        ResultActions kazakh = owner.client().withHeader("Accept-Language", "kk").get(url("search?q=" + token));
        kazakh.andExpect(jsonPath("$[0].name").value("Йогурт қазақша"));
        owner.client().withoutHeader("Accept-Language");
    }

    @Test
    void theSearchNeedsTwoCharactersAndTheRightOrganization() throws Exception {
        search("q=a").andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("q"));
        search("q=").andExpect(status().isBadRequest());
        owner.client().get(url("search")).andExpect(status().isBadRequest());

        // an analyst may search (SUPPLIER_DATA_READ); a café and an outsider get a 404
        TestUser analyst = registerAndLogin("products-analyst");
        owner.client().post("/api/organizations/" + org + "/members", Map.of("email", analyst.email(), "role", "MEMBER"));
        analyst.client().get(url("search?q=" + token)).andExpect(status().isOk());
        TestUser cafeOwner = registerAndLogin("products-cafe");
        UUID cafe = createOrganization(cafeOwner, "Кафе " + UUID.randomUUID(), "CAFE");
        cafeOwner.client().get("/api/organizations/" + cafe + "/supplier/products/search?q=" + token).andExpect(status().isNotFound());
        registerAndLogin("products-outsider").client().get(url("search?q=" + token)).andExpect(status().isNotFound());
        newClient().get(url("search?q=" + token)).andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------------------------------------ create

    @Test
    void aNewProductIsUnreviewedAndHasItsPicture() throws Exception {
        String image = uploadImage(owner, org);
        Map<String, Object> body = product("Микрозелень " + token, image);
        body.put("brand", "Зелёный дом");
        body.put("description", Map.of("ru", "Смесь", "kk", "Қоспа"));

        ResultActions created = create(owner, body).andExpect(status().isCreated())
                .andExpect(jsonPath("$.reviewStatus").value("UNREVIEWED"))
                .andExpect(jsonPath("$.name").value("Микрозелень " + token))
                .andExpect(jsonPath("$.categoryId").value(category.toString()))
                .andExpect(jsonPath("$.brand").value("Зелёный дом"))
                .andExpect(jsonPath("$.baseUnit").value("KG"))
                .andExpect(jsonPath("$.imageUrl").value("/api/files/" + image + "/content"))
                .andExpect(jsonPath("$.isDemo").value(false))
                .andExpect(jsonPath("$.offers.count").value(0))
                .andExpect(jsonPath("$.offers.priceFrom").value(nullValue()))
                .andExpect(jsonPath("$.description").value("Смесь"));
        String id = JsonPath.read(body(created), "$.id");

        Map<String, Object> row = jdbc.queryForMap("select review_status, created_by_supplier_id, created_by_user_id, image_url, "
                + "is_demo, archived, version from product where id = ?::uuid", id);
        assertThat(row.get("review_status")).isEqualTo("UNREVIEWED");
        assertThat(row.get("created_by_supplier_id")).isEqualTo(ownSupplier());
        assertThat(row.get("created_by_user_id")).isEqualTo(owner.id());
        assertThat(row.get("image_url")).isEqualTo("/api/files/" + image + "/content");
        assertThat(row.get("is_demo")).isEqualTo(false);

        // the supplier finds it, and the picture is served
        search("q=" + token).andExpect(jsonPath("$[0].id").value(id)).andExpect(jsonPath("$[0].reviewStatus").value("UNREVIEWED"));
        owner.client().get("/api/files/" + image + "/content").andExpect(status().isOk());
    }

    @Test
    void thePictureMustBeAReadyProductPictureOfThisOrganization() throws Exception {
        TestUser stranger = registerAndLogin("products-stranger");
        UUID otherOrg = createOrganization(stranger, "Другой " + UUID.randomUUID(), "SUPPLIER");
        String foreign = uploadImage(stranger, otherOrg);
        create(owner, product("Чужое фото " + token, foreign)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("imageFileId"));
        create(owner, product("Нет фото " + token, UUID.randomUUID().toString())).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("imageFileId"));
        Map<String, Object> without = product("Без фото " + token, "x");
        without.remove("imageFileId");
        create(owner, without).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("imageFileId"));

        // a file of another purpose, even this organization's
        UUID document = UUID.randomUUID();
        jdbc.update("insert into stored_file (id, organization_id, purpose, name, content_type, size_bytes, storage_key, created_at) "
                + "values (?, ?, 'DOCUMENT', 'd.pdf', 'application/pdf', 3, ?, now())", document, org, document.toString());
        create(owner, product("Документ " + token, document.toString())).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("imageFileId"));
        assertThat(count("name_ru like '%" + token + "%'")).isZero();
    }

    @Test
    void createRejectsWhatCannotBeStored() throws Exception {
        String image = uploadImage(owner, org);
        create(owner, product("   ", image)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("name.ru"));
        Map<String, Object> noName = product("x", image);
        noName.remove("name");
        create(owner, noName).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("name"));
        Map<String, Object> noUnit = product("Без единицы " + token, image);
        noUnit.remove("baseUnit");
        create(owner, noUnit).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("baseUnit"));
        Map<String, Object> noCategory = product("Без категории " + token, image);
        noCategory.remove("categoryId");
        create(owner, noCategory).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("categoryId"));
        Map<String, Object> badAttribute = product("Свойство " + token, image);
        badAttribute.put("attributes", List.of(Map.of("key", "nothing_like_it", "value", "1")));
        create(owner, badAttribute).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("attributes[0].key"));

        Map<String, Object> unknownCategory = product("Нет категории " + token, image);
        unknownCategory.put("categoryId", UUID.randomUUID());
        create(owner, unknownCategory).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        UUID archived = insertCategory(null, "c-" + UUID.randomUUID(), "Архив " + UUID.randomUUID(), null, 0, "[]", true);
        Map<String, Object> inArchived = product("В архиве " + token, image);
        inArchived.put("categoryId", archived);
        create(owner, inArchived).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ARCHIVED_REFERENCE"))
                .andExpect(jsonPath("$.entity").value("CATEGORY"));
        assertThat(count("name_ru like '%" + token + "%'")).isZero();
    }

    @Test
    void theCharacteristicsAreCheckedAgainstTheCategory() throws Exception {
        UUID dairy = insertCategory(null, "c-" + UUID.randomUUID(), "Молочка " + UUID.randomUUID(), null, 0, """
                [{"key":"fat_percent","name":{"ru":"Жирность","kk":"Майлылығы"},"type":"NUMBER","unit":"%",
                  "options":null,"filterable":true,"matchRelevant":true}]""", false);
        String image = uploadImage(owner, org);
        Map<String, Object> good = product("Молоко " + token, image);
        good.put("categoryId", dairy);
        good.put("attributes", List.of(Map.of("key", "fat_percent", "value", "3.2")));
        create(owner, good).andExpect(status().isCreated()).andExpect(jsonPath("$.attributes[0].display").value("3,2 %"))
                .andExpect(jsonPath("$.attributeDefs[0].key").value("fat_percent"));

        Map<String, Object> notANumber = product("Молоко 2 " + token, image);
        notANumber.put("categoryId", dairy);
        notANumber.put("attributes", List.of(Map.of("key", "fat_percent", "value", "много")));
        create(owner, notANumber).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("attributes[0].value"));
    }

    @Test
    void anAnalystCannotCreateAndAFileOfACafeCannotBeUsed() throws Exception {
        TestUser analyst = registerAndLogin("products-analyst2");
        owner.client().post("/api/organizations/" + org + "/members", Map.of("email", analyst.email(), "role", "MEMBER"));
        String image = uploadImage(owner, org);
        create(analyst, product("Аналитик " + token, image)).andExpect(status().isForbidden());

        TestUser cafeOwner = registerAndLogin("products-cafe2");
        UUID cafe = createOrganization(cafeOwner, "Кафе " + UUID.randomUUID(), "CAFE");
        cafeOwner.client().post("/api/organizations/" + cafe + "/supplier/products", product("Кафе " + token, image))
                .andExpect(status().isNotFound());
        registerAndLogin("products-outsider2").client().post(url(""), product("Чужой " + token, image)).andExpect(status().isNotFound());
        assertThat(count("name_ru like '%" + token + "%'")).isZero();
    }

    // ------------------------------------------------------------------------------------------------ the article of an offer

    @Test
    void theArticleIsMadeByTheServerAndNeverChanges() throws Exception {
        Map<String, Object> input = offer("Сметана 20%", 12, "400", "G");
        input.put("sku", "FROM-THE-CLIENT");
        String id = JsonPath.read(body(owner.client().post(offersUrl(), input).andExpect(status().isCreated())
                .andExpect(jsonPath("$.sku").value("SMETANA-20-400G-X12"))), "$.id");

        // a second offer of the same title and pack gets a number; another pack does not
        owner.client().post(offersUrl(), offer("Сметана 20%", 12, "400", "G")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.sku").value("SMETANA-20-400G-X12-2"));
        owner.client().post(offersUrl(), offer("Сметана 20%", 12, "400", "G")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.sku").value("SMETANA-20-400G-X12-3"));
        owner.client().post(offersUrl(), offer("Сметана 20%", 6, "1", "KG")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.sku").value("SMETANA-20-1KG-X6"));

        // a new title, a new pack and a sent "sku" change nothing
        Map<String, Object> patch = new LinkedHashMap<>();
        patch.put("title", "Сметана 15%");
        patch.put("sku", "ANOTHER");
        patch.put("pack", Map.of("kind", "CRATE", "innerCount", 6, "content", Map.of("value", "200", "unit", "G")));
        patch.put("version", 0);
        owner.client().patch(offersUrl() + "/" + id, patch).andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Сметана 15%")).andExpect(jsonPath("$.sku").value("SMETANA-20-400G-X12"));
        Map<String, Object> clear = new LinkedHashMap<>();
        clear.put("sku", null);
        clear.put("version", 1);
        owner.client().patch(offersUrl() + "/" + id, clear).andExpect(status().isOk())
                .andExpect(jsonPath("$.sku").value("SMETANA-20-400G-X12"));

        // another supplier has its own numbers
        TestUser other = registerAndLogin("products-other-supplier");
        UUID otherOrg = createOrganization(other, "Другой " + UUID.randomUUID(), "SUPPLIER");
        other.client().post("/api/organizations/" + otherOrg + "/supplier/offers", offer("Сметана 20%", 12, "400", "G"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.sku").value("SMETANA-20-400G-X12"));
    }

    @Test
    void anOfferOnAnUnreviewedProductIsMarkedAndMayBePublished() throws Exception {
        String image = uploadImage(owner, org);
        String product = JsonPath.read(body(create(owner, product("Новый " + token, image))), "$.id");
        owner.client().get("/api/organizations/" + org + "/supplier/profile").andExpect(status().isOk());
        jdbc.update("update supplier set verification_status = 'VERIFIED', published_at = now() where organization_id = ?", org);

        Map<String, Object> input = offer("Новый " + token, 1, "1", "KG");
        input.put("productId", product);
        input.put("categoryId", category);
        String offerId = JsonPath.read(body(owner.client().post(offersUrl(), input).andExpect(status().isCreated())
                .andExpect(jsonPath("$.productReviewStatus").value("UNREVIEWED"))), "$.id");
        owner.client().post(offersUrl() + "/publish", Map.of("offerIds", List.of(offerId))).andExpect(status().isOk())
                .andExpect(jsonPath("$.published", contains(offerId))).andExpect(jsonPath("$.rejected", hasSize(0)));
        owner.client().get(offersUrl() + "/" + offerId).andExpect(jsonPath("$.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.productReviewStatus").value("UNREVIEWED"));
        owner.client().get(offersUrl() + "?q=" + token).andExpect(jsonPath("$.items[0].productReviewStatus").value("UNREVIEWED"));

        // an offer without a product has no status; one on a verified product is VERIFIED
        owner.client().post(offersUrl(), offer("Без товара", 1, "1", "KG")).andExpect(jsonPath("$.productReviewStatus").value(nullValue()));
        Map<String, Object> toVerified = offer("На проверенном", 1, "1", "KG");
        toVerified.put("productId", insertProduct("Проверенный " + token, "VERIFIED", null, false, category));
        owner.client().post(offersUrl(), toVerified).andExpect(jsonPath("$.productReviewStatus").value("VERIFIED"));
    }

    // ------------------------------------------------------------------------------------------------ helpers

    private String url(String tail) {
        return "/api/organizations/" + org + "/supplier/products" + (tail.isEmpty() ? "" : "/" + tail);
    }

    private String offersUrl() {
        return "/api/organizations/" + org + "/supplier/offers";
    }

    /**
     * The search is by text, and a text search also finds what only looks like it. Every test has a category of its own, so
     * the search is narrowed by it: what other tests made cannot get in.
     */
    private ResultActions search(String query) throws Exception {
        String narrowed = query.contains("categoryId") || !query.contains("q=" + token) ? query : query + "&categoryId=" + category;
        return owner.client().get(url("search?" + narrowed));
    }

    private ResultActions create(TestUser who, Map<String, Object> body) throws Exception {
        return who.client().post(url(""), body);
    }

    private Map<String, Object> product(String name, String imageFileId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("categoryId", category);
        body.put("name", Map.of("ru", name));
        body.put("baseUnit", "KG");
        body.put("imageFileId", imageFileId);
        return body;
    }

    private static Map<String, Object> offer(String title, int inner, String value, String unit) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("title", title);
        body.put("pack", Map.of("kind", "CRATE", "innerCount", inner, "content", Map.of("value", value, "unit", unit)));
        Map<String, Object> price = new LinkedHashMap<>();
        price.put("amount", null);
        price.put("per", "PACK");
        body.put("price", price);
        body.put("availability", "UNKNOWN");
        return body;
    }

    /** A real upload through the API, as the frontend does it; the id of the file. */
    private String uploadImage(TestUser who, UUID organization) throws Exception {
        ResultActions uploaded = who.client().send(HttpMethod.POST, "/api/organizations/" + organization + "/files",
                new FilePart("file", "p.png", "image/png", RouteWorld.PNG, Map.of("purpose", "PRODUCT_IMAGE")));
        uploaded.andExpect(status().isCreated());
        return JsonPath.read(body(uploaded), "$.id");
    }

    /** The profile of the supplier, which the first request of the cabinet makes. */
    private UUID ownSupplier() throws Exception {
        owner.client().get("/api/organizations/" + org + "/supplier/profile").andExpect(status().isOk());
        return jdbc.queryForObject("select id from supplier where organization_id = ?", UUID.class, org);
    }

    private UUID insertSupplier() {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into supplier (id, name, source_kind, created_at, updated_at, version) "
                + "values (?, 'Другой поставщик', 'OPERATOR', now(), now(), 0)", id);
        return id;
    }

    private UUID insertProduct(String name, String reviewStatus, UUID creator, boolean archived, UUID categoryId) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into product (id, category_id, name_ru, base_unit, review_status, created_by_supplier_id, archived, "
                + "created_at, updated_at, version) values (?, ?, ?, 'KG', ?, ?, ?, now(), now(), 0)",
                id, categoryId, name, reviewStatus, creator, archived);
        return id;
    }

    private int count(String condition) {
        return jdbc.queryForObject("select count(*) from product where " + condition, Integer.class);
    }
}
