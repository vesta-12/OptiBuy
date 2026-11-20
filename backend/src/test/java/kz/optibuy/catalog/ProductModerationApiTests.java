package kz.optibuy.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
 * The moderation of products that suppliers made (D-32): what a café sees before and after an operator decides, the queue,
 * {@code verify} and {@code merge} with the order of their checks, and who may reach them at all.
 */
class ProductModerationApiTests extends CatalogApiTestSupport {

    private TestUser operator;
    private UUID category;
    private UUID supplier;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        startCafe("moderation-cafe");
        operator = registerAndLogin("moderation-operator");
        jdbc.update("insert into staff_member (user_id, role, created_at) values (?, 'OPERATOR', now())", operator.id());
        category = insertCategory("Категория " + UUID.randomUUID(), "[]");
        supplier = insertSupplier(true);
        token = token();
    }

    // ------------------------------------------------------------------------------------------------ what a café sees

    @Test
    void aCafeSeesNeitherTheProductNorItsOffersUntilAnOperatorVerifiesIt() throws Exception {
        UUID product = unreviewed("Брынза " + token);
        UUID offer = insertLitre(supplier, product, "1500.00");

        hiddenFromCafe(product, offer);
        // the creator's profile is published, which used to be enough (D-07); it is not any more
        assertThat(jdbc.queryForObject("select published_at is not null from supplier where id = ?", Boolean.class, supplier)).isTrue();

        verify(product).andExpect(status().isOk());

        get("/products?categoryId=" + category).andExpect(jsonPath("$.items", hasSize(1))).andExpect(jsonPath("$.items[0].id").value(product.toString()))
                .andExpect(jsonPath("$.items[0].reviewStatus").value("VERIFIED")).andExpect(jsonPath("$.items[0].offers.count").value(1));
        get("/products/" + product).andExpect(status().isOk());
        get("/products/" + product + "/offers").andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        get("/offers/" + offer).andExpect(status().isOk());
    }

    @Test
    void anOfferOfAVerifiedProductIsNotHiddenByThisRule() throws Exception {
        UUID product = insertProduct(category, "Проверенный " + token, "L");
        UUID offer = insertLitre(supplier, product, "900.00");

        get("/products/" + product + "/offers").andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        get("/offers/" + offer).andExpect(status().isOk());
        get("/suppliers/" + supplier + "/offers").andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void mergeMovesTheOffersAndTheyAppearUnderTheTarget() throws Exception {
        UUID source = unreviewed("Молоко " + token + " дубль");
        UUID target = insertProduct(category, "Молоко " + token, "L");
        UUID published = insertLitre(supplier, source, "800.00");
        UUID draft = insertOffer(supplier, source, 1, "1", "L", "810.00", "PACK", "DRAFT", null);
        UUID archivedOffer = insertOffer(supplier, source, 1, "1", "L", "820.00", "PACK", "ARCHIVED", null);
        UUID existing = insertLitre(supplier, target, "850.00");
        get("/products/" + source).andExpect(status().isNotFound());
        get("/offers/" + published).andExpect(status().isNotFound());
        get("/products/" + target + "/offers").andExpect(jsonPath("$.totalElements").value(1));

        merge(source, target, 0).andExpect(status().isOk())
                .andExpect(jsonPath("$.movedOffers").value(3))
                .andExpect(jsonPath("$.source.id").value(source.toString()))
                .andExpect(jsonPath("$.source.archived").value(true))
                .andExpect(jsonPath("$.source.mergedIntoProductId").value(target.toString()))
                .andExpect(jsonPath("$.source.reviewStatus").value("UNREVIEWED"))
                .andExpect(jsonPath("$.source.version").value(1))
                .andExpect(jsonPath("$.source.offersCount").value(0))
                .andExpect(jsonPath("$.source.updatedBy.id").value(operator.id().toString()))
                .andExpect(jsonPath("$.target.id").value(target.toString()))
                .andExpect(jsonPath("$.target.archived").value(false))
                .andExpect(jsonPath("$.target.offersCount").value(3))
                .andExpect(jsonPath("$.target.version").value(0));

        for (UUID offer : new UUID[] {published, draft, archivedOffer}) {
            assertThat(jdbc.queryForObject("select product_id from offer where id = ?", UUID.class, offer)).isEqualTo(target);
        }
        assertThat(jdbc.queryForObject("select product_id from offer where id = ?", UUID.class, existing)).isEqualTo(target);

        get("/products/" + target + "/offers").andExpect(jsonPath("$.totalElements").value(2));
        get("/offers/" + published).andExpect(status().isOk());
        get("/offers/" + draft).andExpect(status().isNotFound());
        get("/products/" + source).andExpect(status().isNotFound());
        get("/products?categoryId=" + category).andExpect(jsonPath("$.items", hasSize(1))).andExpect(jsonPath("$.items[0].id").value(target.toString()));
    }

    // ------------------------------------------------------------------------------------------------ verify

    @Test
    void verifyMarksWhoAndWhenAndIsRepeatable() throws Exception {
        UUID product = unreviewed("Творог " + token);

        verify(product).andExpect(status().isOk())
                .andExpect(jsonPath("$.reviewStatus").value("VERIFIED"))
                .andExpect(jsonPath("$.reviewedBy.id").value(operator.id().toString()))
                .andExpect(jsonPath("$.reviewedAt").isNotEmpty())
                .andExpect(jsonPath("$.origin.kind").value("SUPPLIER"))
                .andExpect(jsonPath("$.mergedIntoProductId").value(nullValue()))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.archived").value(false));
        Long version = jdbc.queryForObject("select version from product where id = ?", Long.class, product);
        // the second time answers with the same state and writes nothing
        verify(product).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(version));
        assertThat(jdbc.queryForObject("select version from product where id = ?", Long.class, product)).isEqualTo(version);
    }

    @Test
    void verifyOfAnArchivedOrMissingProductIsRefused() throws Exception {
        UUID archived = unreviewed("Архивный " + token);
        jdbc.update("update product set archived = true where id = ?", archived);

        verify(archived).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ARCHIVED_REFERENCE"))
                .andExpect(jsonPath("$.entity").value("PRODUCT"));
        assertThat(jdbc.queryForObject("select review_status from product where id = ?", String.class, archived)).isEqualTo("UNREVIEWED");
        verify(UUID.randomUUID()).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    // ------------------------------------------------------------------------------------------------ merge

    @Test
    void mergeChecksInTheOrderOfTheContractAndWritesNothingWhenItRefuses() throws Exception {
        UUID source = unreviewed("Источник " + token);
        UUID target = insertProduct(category, "Цель " + token, "L");
        UUID archivedTarget = insertProduct(category, "Архивная цель " + token, "L");
        jdbc.update("update product set archived = true where id = ?", archivedTarget);
        UUID offer = insertLitre(supplier, source, "800.00");
        UUID missing = UUID.randomUUID();

        // 1. the source is not found
        merge(missing, target, 0).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        // 3. the same product on both sides
        merge(source, source, 0).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("intoProductId"));
        // 4. the target is not found, or archived
        merge(source, missing, 0).andExpect(status().isNotFound());
        merge(source, archivedTarget, 0).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ARCHIVED_REFERENCE"))
                .andExpect(jsonPath("$.entity").value("PRODUCT"));
        // 5. a stale version of the source; and before it, a target that is missing
        merge(source, target, 7).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));
        merge(source, missing, 7).andExpect(status().isNotFound());
        // missing fields
        operator.client().post("/api/admin/products/" + source + "/merge", Map.of("version", 0)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("intoProductId"));
        operator.client().post("/api/admin/products/" + source + "/merge", Map.of("intoProductId", target)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("version"));

        assertThat(jdbc.queryForObject("select archived from product where id = ?", Boolean.class, source)).isFalse();
        assertThat(jdbc.queryForObject("select version from product where id = ?", Long.class, source)).isZero();
        assertThat(jdbc.queryForObject("select product_id from offer where id = ?", UUID.class, offer)).isEqualTo(source);
    }

    @Test
    void aRepeatedMergeIsArchivedReferenceBeforeItIsAStaleVersion() throws Exception {
        UUID source = unreviewed("Повтор " + token);
        UUID target = insertProduct(category, "Цель повтора " + token, "L");
        merge(source, target, 0).andExpect(status().isOk());

        // a retry of the same request sends the old version, and gets ARCHIVED_REFERENCE, not CONCURRENT_MODIFICATION
        merge(source, target, 0).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ARCHIVED_REFERENCE"))
                .andExpect(jsonPath("$.entity").value("PRODUCT"));
        // an archived source is checked before the self-merge, and before a target that does not exist
        merge(source, source, 0).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ARCHIVED_REFERENCE"));
        merge(source, UUID.randomUUID(), 0).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ARCHIVED_REFERENCE"));
        // a product that was merged cannot be the target of another merge
        UUID other = unreviewed("Другой " + token);
        merge(other, source, 0).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ARCHIVED_REFERENCE"));
    }

    @Test
    void aMergeNeverTouchesTheOffersOfOtherProducts() throws Exception {
        UUID source = unreviewed("Свой " + token);
        UUID target = insertProduct(category, "Цель " + token, "L");
        UUID bystander = insertProduct(category, "Сторонний " + token, "L");
        UUID bystanderOffer = insertLitre(supplier, bystander, "700.00");
        insertLitre(supplier, source, "800.00");

        merge(source, target, 0).andExpect(status().isOk()).andExpect(jsonPath("$.movedOffers").value(1));
        assertThat(jdbc.queryForObject("select product_id from offer where id = ?", UUID.class, bystanderOffer)).isEqualTo(bystander);
    }

    @Test
    void productsOfDifferentBrandsAreNotMerged() throws Exception {
        UUID source = unreviewed("Сметана " + token);
        UUID target = insertProduct(category, "Сметана " + token + " проверенная", "L");
        jdbc.update("update product set brand = 'Ферма Алатау' where id = ?", target);
        UUID offer = insertLitre(supplier, source, "800.00");

        // none against some, and some against others
        merge(source, target, 0).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BRAND_MISMATCH"));
        jdbc.update("update product set brand = 'Простоквашино' where id = ?", source);
        merge(source, target, 0).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BRAND_MISMATCH"));
        // the order of the checks: a stale version comes first, and nothing is written when the merge is refused
        merge(source, target, 7).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));
        assertThat(jdbc.queryForObject("select archived from product where id = ?", Boolean.class, source)).isFalse();
        assertThat(jdbc.queryForObject("select product_id from offer where id = ?", UUID.class, offer)).isEqualTo(source);

        // the same brand, spelled another way, is the same brand; the offers take the brand of the target
        jdbc.update("update product set brand = '«ФЕРМА алатау»' where id = ?", source);
        merge(source, target, 0).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select brand from offer where id = ?", String.class, offer)).isEqualTo("Ферма Алатау");
    }

    // ------------------------------------------------------------------------------------------------ the queue

    @Test
    void theQueueFiltersAndSorts() throws Exception {
        UUID first = unreviewed("Очередь А " + token);
        jdbc.update("update product set created_at = now() - interval '2 hours' where id = ?", first);
        UUID second = unreviewed("Очередь Б " + token);
        UUID verified = insertProduct(category, "Очередь В " + token, "L");
        UUID archived = unreviewed("Очередь Г " + token);
        jdbc.update("update product set archived = true where id = ?", archived);
        insertLitre(supplier, second, "800.00");
        insertLitre(supplier, second, "810.00");
        insertLitre(supplier, first, "820.00");
        String q = "q=" + token;

        // the queue: unreviewed, the oldest first
        list(q + "&reviewStatus=UNREVIEWED&sort=createdAt,asc").andExpect(jsonPath("$.items[*].id", contains(first.toString(), second.toString())))
                .andExpect(jsonPath("$.totalElements").value(2)).andExpect(jsonPath("$.page").value(0));
        list(q + "&reviewStatus=UNREVIEWED&sort=createdAt,desc").andExpect(jsonPath("$.items[0].id").value(second.toString()));
        list(q + "&reviewStatus=VERIFIED").andExpect(jsonPath("$.items[*].id", contains(verified.toString())))
                .andExpect(jsonPath("$.items[0].origin.kind").value("OPERATOR"))
                .andExpect(jsonPath("$.items[0].reviewStatus").value("VERIFIED"));
        list(q + "&originKind=SUPPLIER&sort=name,asc").andExpect(jsonPath("$.items[*].id", contains(first.toString(), second.toString())));
        list(q + "&originKind=OPERATOR").andExpect(jsonPath("$.items[*].id", contains(verified.toString())));
        list(q + "&sort=offersCount,desc&originKind=SUPPLIER").andExpect(jsonPath("$.items[0].id").value(second.toString()))
                .andExpect(jsonPath("$.items[0].offersCount").value(2)).andExpect(jsonPath("$.items[1].offersCount").value(1));
        list(q + "&archived=true").andExpect(jsonPath("$.items[*].id", contains(archived.toString())))
                .andExpect(jsonPath("$.items[0].archived").value(true));
        list(q + "&categoryId=" + UUID.randomUUID()).andExpect(jsonPath("$.items", hasSize(0)));
        list(q + "&categoryId=" + category + "&size=2&page=1").andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.totalElements").value(3)).andExpect(jsonPath("$.totalPages").value(2));
        list(q + "&sort=password").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_SORT"));
        list(q + "&reviewStatus=MAYBE").andExpect(status().isBadRequest());
    }

    @Test
    void aProductOfASupplierShowsItsOriginAndWhoMadeIt() throws Exception {
        TestUser supplierOwner = registerAndLogin("moderation-supplier");
        UUID org = createOrganization(supplierOwner, "Поставщик " + UUID.randomUUID(), "SUPPLIER");
        String image = JsonPath.read(body(supplierOwner.client().send(HttpMethod.POST, "/api/organizations/" + org + "/files",
                new FilePart("file", "p.png", "image/png", RouteWorld.PNG, Map.of("purpose", "PRODUCT_IMAGE")))), "$.id");
        supplierOwner.client().post("/api/organizations/" + org + "/supplier/products",
                Map.of("categoryId", category, "name", Map.of("ru", "Свой товар " + token), "unbranded", true, "baseUnit", "KG", "imageFileId", image))
                .andExpect(status().isCreated());

        list("q=" + token + "&reviewStatus=UNREVIEWED").andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].origin.kind").value("SUPPLIER"))
                .andExpect(jsonPath("$.items[0].origin.supplierOrganizationId").value(org.toString()))
                .andExpect(jsonPath("$.items[0].name.ru").value("Свой товар " + token))
                .andExpect(jsonPath("$.items[0].name.kk").value(nullValue()))
                .andExpect(jsonPath("$.items[0].imageUrl").value("/api/files/" + image + "/content"))
                .andExpect(jsonPath("$.items[0].createdBy.id").value(supplierOwner.id().toString()))
                .andExpect(jsonPath("$.items[0].createdBy.displayName").isNotEmpty())
                .andExpect(jsonPath("$.items[0].updatedBy").value(nullValue()))
                .andExpect(jsonPath("$.items[0].reviewedBy").value(nullValue()))
                .andExpect(jsonPath("$.items[0].isDemo").value(false))
                .andExpect(jsonPath("$.items[0].offersCount").value(0))
                .andExpect(jsonPath("$.items[0].version").value(0));
    }

    // ------------------------------------------------------------------------------------------------ who may reach it

    @Test
    void onlyAnOperatorReachesTheModeration() throws Exception {
        UUID product = unreviewed("Закрытый " + token);
        UUID target = insertProduct(category, "Цель " + token, "L");
        TestUser supplierOwner = registerAndLogin("moderation-supplier2");
        createOrganization(supplierOwner, "Поставщик " + UUID.randomUUID(), "SUPPLIER");

        for (TestUser stranger : new TestUser[] {owner, supplierOwner}) {
            stranger.client().get("/api/admin/products").andExpect(status().isNotFound());
            stranger.client().post("/api/admin/products/" + product + "/verify", null).andExpect(status().isNotFound());
            stranger.client().post("/api/admin/products/" + product + "/merge", Map.of("intoProductId", target, "version", 0))
                    .andExpect(status().isNotFound());
        }
        newClient().get("/api/admin/products").andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("select review_status from product where id = ?", String.class, product)).isEqualTo("UNREVIEWED");
        assertThat(jdbc.queryForObject("select archived from product where id = ?", Boolean.class, product)).isFalse();
    }

    // ------------------------------------------------------------------------------------------------ helpers

    private UUID unreviewed(String name) {
        return insertProduct(category, name, "L", "UNREVIEWED", supplier);
    }

    private void hiddenFromCafe(UUID product, UUID offer) throws Exception {
        get("/products?categoryId=" + category).andExpect(jsonPath("$.items", hasSize(0)));
        get("/products/" + product).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        get("/products/" + product + "/offers").andExpect(status().isNotFound());
        get("/offers/" + offer).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        get("/suppliers/" + supplier + "/offers").andExpect(jsonPath("$.totalElements").value(0));
        get("/products?categoryId=" + category + "&onlyWithOffers=true").andExpect(jsonPath("$.items", hasSize(0)));
    }

    private ResultActions verify(UUID product) throws Exception {
        return operator.client().post("/api/admin/products/" + product + "/verify", null);
    }

    private ResultActions merge(UUID source, UUID target, long version) throws Exception {
        return operator.client().post("/api/admin/products/" + source + "/merge", Map.of("intoProductId", target, "version", version));
    }

    private ResultActions list(String query) throws Exception {
        return operator.client().get("/api/admin/products?" + query);
    }
}
