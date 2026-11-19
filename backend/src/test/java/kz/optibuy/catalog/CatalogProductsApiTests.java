package kz.optibuy.catalog;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import kz.optibuy.ApiClient;
import kz.optibuy.IntegrationTestSupport;

/**
 * The product list and the product card of a café (M-02, F-CAT-01, F-CAT-02; C-02, C-03). Products and offers have no
 * API yet, so they are seeded by SQL. The database is shared by all tests: every test makes its own category and
 * searches inside it, or by a token nobody else uses.
 */
class CatalogProductsApiTests extends IntegrationTestSupport {

    private TestUser owner;
    private UUID org;
    private UUID category;
    private UUID publishedSupplier;

    @BeforeEach
    void setUp() throws Exception {
        owner = registerAndLogin("catalog-owner");
        org = createOrganization(owner, "Cafe", "CAFE");
        category = insertCategory("Категория " + token(), "[]");
        publishedSupplier = insertSupplier(true);
    }

    // ------------------------------------------------------------------------------------------------ search

    @Test
    void searchFindsAProductByRussianNameKazakhNameBrandAndSynonym() throws Exception {
        String ru = token();
        String kk = token();
        String brand = token();
        String synonym = token();
        UUID product = insertProduct(category, "Молоко " + ru, "Сүт " + kk, brand, synonym, "L", "[]", "VERIFIED", null);

        for (String q : List.of(ru, kk, brand, synonym)) {
            list("?q=" + q).andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[0].id").value(product.toString()));
        }
        list("?q=" + token()).andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(0)))
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void searchIgnoresCaseAndTreatsYoAsYe() throws Exception {
        String tok = token();
        UUID honey = insertProduct(category, "Мёд " + tok, null, null, null, "KG", "[]", "VERIFIED", null);

        list("?categoryId=" + category + "&q=МЕД " + tok.toUpperCase()).andExpect(jsonPath("$.items[0].id").value(honey.toString()));
        list("?categoryId=" + category + "&q=мёд").andExpect(jsonPath("$.items[0].id").value(honey.toString()));

        UUID bread = insertProduct(category, "Хлеб " + tok, null, null, null, "KG", "[]", "VERIFIED", null);
        list("?categoryId=" + category + "&q=ХЛЕБ").andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].id").value(bread.toString()));
    }

    @Test
    void searchToleratesATypo() throws Exception {
        UUID milk = insertProduct(category, "Молоко", null, null, null, "L", "[]", "VERIFIED", null);

        list("?categoryId=" + category + "&q=малоко").andExpect(jsonPath("$.items[0].id").value(milk.toString()));
        list("?categoryId=" + category + "&q=сталь").andExpect(jsonPath("$.items", hasSize(0)));
    }

    @Test
    void relevanceListsTheExactMatchBeforeTheTypo() throws Exception {
        UUID typo = insertProduct(category, "Молоко", null, null, null, "L", "[]", "VERIFIED", null);
        UUID exact = insertProduct(category, "Малоко особое", null, null, null, "L", "[]", "VERIFIED", null);

        list("?categoryId=" + category + "&q=малоко").andExpect(jsonPath("$.items[0].id").value(exact.toString()))
                .andExpect(jsonPath("$.items[1].id").value(typo.toString()));
        list("?categoryId=" + category + "&q=малоко&sort=relevance").andExpect(jsonPath("$.items[0].id").value(exact.toString()));
    }

    // ------------------------------------------------------------------------------------------------ filters

    @Test
    void filtersByCategoryBrandAndAttribute() throws Exception {
        UUID otherCategory = insertCategory("Другая " + token(), "[]");
        String attributes32 = "[{\"key\":\"fat_percent\",\"value\":\"3.2\"}]";
        String attributes25 = "[{\"key\":\"fat_percent\",\"value\":\"2.5\"}]";
        UUID a = insertProduct(category, "Молоко А " + token(), null, "Alatau", null, "L", attributes32, "VERIFIED", null);
        UUID b = insertProduct(category, "Молоко Б " + token(), null, "Brand-B", null, "L", attributes25, "VERIFIED", null);
        insertProduct(otherCategory, "Молоко В " + token(), null, "Alatau", null, "L", attributes32, "VERIFIED", null);

        list("?categoryId=" + category).andExpect(jsonPath("$.totalElements").value(2));
        // brand is compared without case and may be repeated
        list("?categoryId=" + category + "&brand=ALATAU").andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].id").value(a.toString()));
        list("?categoryId=" + category + "&brand=alatau&brand=brand-b").andExpect(jsonPath("$.totalElements").value(2));
        list("?categoryId=" + category + "&attr.fat_percent=2.5").andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].id").value(b.toString()));
        list("?categoryId=" + category + "&attr.fat_percent=3.2&brand=alatau").andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].id").value(a.toString()));
        list("?categoryId=" + category + "&attr.fat_percent=3.2&brand=brand-b").andExpect(jsonPath("$.items", hasSize(0)));
        // the category is matched exactly: a parent does not include its subcategories
        UUID child = insertCategory("Дочерняя " + token(), "[]");
        jdbc.update("update category set parent_id = ? where id = ?", category, child);
        insertProduct(child, "Молоко Г " + token(), null, null, null, "L", "[]", "VERIFIED", null);
        list("?categoryId=" + category).andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test
    void anAttributeKeyThatIsNotAKeyIsRefused() throws Exception {
        list("?attr.x'%20or%201=1=1").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        list("?attr.fat_percent=").andExpect(status().isBadRequest());
    }

    @Test
    void onlyWithOffersKeepsProductsWithAVisibleOffer() throws Exception {
        UUID with = insertProduct(category, "С предложением " + token(), null, null, null, "L", "[]", "VERIFIED", null);
        insertProduct(category, "Без предложения " + token(), null, null, null, "L", "[]", "VERIFIED", null);
        UUID onlyDraft = insertProduct(category, "Черновик " + token(), null, null, null, "L", "[]", "VERIFIED", null);
        insertLitre(publishedSupplier, with, "1000.00", "PUBLISHED", null);
        insertLitre(publishedSupplier, onlyDraft, "1000.00", "DRAFT", null);

        list("?categoryId=" + category).andExpect(jsonPath("$.totalElements").value(3));
        list("?categoryId=" + category + "&onlyWithOffers=true").andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].id").value(with.toString()));
    }

    @Test
    void onlyMySuppliersIsEmptyUntilRelationshipsExist() throws Exception {
        UUID product = insertProduct(category, "Товар " + token(), null, null, null, "L", "[]", "VERIFIED", null);
        insertLitre(publishedSupplier, product, "1000.00", "PUBLISHED", null);

        list("?categoryId=" + category + "&onlyMySuppliers=true").andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(0))).andExpect(jsonPath("$.totalElements").value(0));
    }

    // ------------------------------------------------------------------------------------------------ sorting and paging

    @Test
    void sortsByNameAndRefusesOtherFields() throws Exception {
        insertProduct(category, "Б товар", null, null, null, "L", "[]", "VERIFIED", null);
        insertProduct(category, "А товар", null, null, null, "L", "[]", "VERIFIED", null);
        insertProduct(category, "В товар", null, null, null, "L", "[]", "VERIFIED", null);

        // without a query the default is the name
        list("?categoryId=" + category).andExpect(jsonPath("$.items[*].name", contains("А товар", "Б товар", "В товар")));
        list("?categoryId=" + category + "&sort=name,desc")
                .andExpect(jsonPath("$.items[*].name", contains("В товар", "Б товар", "А товар")));
        list("?categoryId=" + category + "&size=2&page=1").andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.totalElements").value(3)).andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.page").value(1));
        // relevance without a query is the name
        list("?categoryId=" + category + "&sort=relevance").andExpect(jsonPath("$.items[0].name").value("А товар"));

        list("?sort=price").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_SORT"));
        list("?sort=id").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_SORT"));
    }

    // ------------------------------------------------------------------------------------------------ prices

    @Test
    void priceFromIsTheLowestKnownPricePerBaseUnit() throws Exception {
        UUID milk = insertProduct(category, "Молоко " + token(), null, null, null, "L", "[]", "VERIFIED", null);
        insertLitre(publishedSupplier, milk, null, "PUBLISHED", null);   // price unknown: never counts
        // 6 x 1 L for 9000 a pack: 1500 per litre
        UUID perBottle = insertOffer(publishedSupplier, milk, 6, "1", "L", "9000.00", "PACK", "PUBLISHED", null);
        // a kilogram is not a litre: it is not compared
        insertOffer(publishedSupplier, milk, 1, "1", "KG", "100.00", "PACK", "PUBLISHED", null);
        // 1.10 per millilitre in a pack of 1000 ML: 1100 per litre
        UUID perMl = insertOffer(publishedSupplier, milk, 1, "1000", "ML", "1.10", "ML", "PUBLISHED", null);
        // 6000 ML in a pack for 1300: 216.67 per litre
        UUID perCrate = insertOffer(publishedSupplier, milk, 1, "6000", "ML", "1300.00", "PACK", "PUBLISHED", null);

        list("?categoryId=" + category).andExpect(jsonPath("$.items[0].offers.count").value(5))
                .andExpect(jsonPath("$.items[0].offers.priceFrom.amount.amount").value("216.67"))
                .andExpect(jsonPath("$.items[0].offers.priceFrom.amount.currency").value("KZT"))
                .andExpect(jsonPath("$.items[0].offers.priceFrom.per").value("L"))
                .andExpect(jsonPath("$.items[0].offers.priceFrom.offerId").value(perCrate.toString()));

        jdbc.update("update offer set status = 'ARCHIVED' where id = ?", perCrate);
        list("?categoryId=" + category).andExpect(jsonPath("$.items[0].offers.count").value(4))
                .andExpect(jsonPath("$.items[0].offers.priceFrom.amount.amount").value("1100.00"))
                .andExpect(jsonPath("$.items[0].offers.priceFrom.offerId").value(perMl.toString()));

        jdbc.update("update offer set status = 'ARCHIVED' where id = ?", perMl);
        list("?categoryId=" + category).andExpect(jsonPath("$.items[0].offers.priceFrom.amount.amount").value("1500.00"))
                .andExpect(jsonPath("$.items[0].offers.priceFrom.offerId").value(perBottle.toString()));
    }

    @Test
    void aProductWithOnlyUnknownOrUnconvertiblePricesHasNoPriceFrom() throws Exception {
        UUID tomato = insertProduct(category, "Помидоры " + token(), null, null, null, "KG", "[]", "VERIFIED", null);
        insertOffer(publishedSupplier, tomato, 1, "1", "KG", null, "PACK", "PUBLISHED", null);
        insertLitre(publishedSupplier, tomato, "500.00", "PUBLISHED", null);
        insertOffer(publishedSupplier, tomato, 10, "1", "PCS", "500.00", "PACK", "PUBLISHED", null);

        list("?categoryId=" + category).andExpect(jsonPath("$.items[0].offers.count").value(3))
                .andExpect(jsonPath("$.items[0].offers.priceFrom").value(nullValue()));
    }

    // ------------------------------------------------------------------------------------------------ what a café may see

    @Test
    void offersOfAnUnpublishedSupplierAndUnpublishedOffersAreNotCounted() throws Exception {
        UUID hidden = insertSupplier(false);
        UUID product = insertProduct(category, "Товар " + token(), null, null, null, "L", "[]", "VERIFIED", null);
        insertLitre(hidden, product, "100.00", "PUBLISHED", null);
        insertLitre(publishedSupplier, product, "900.00", "DRAFT", null);
        insertLitre(publishedSupplier, product, "800.00", "PUBLISHED", null);

        list("?categoryId=" + category).andExpect(jsonPath("$.items[0].offers.count").value(1))
                .andExpect(jsonPath("$.items[0].offers.priceFrom.amount.amount").value("800.00"));

        jdbc.update("update supplier set published_at = now() where id = ?", hidden);
        list("?categoryId=" + category).andExpect(jsonPath("$.items[0].offers.count").value(2))
                .andExpect(jsonPath("$.items[0].offers.priceFrom.amount.amount").value("100.00"));
    }

    @Test
    void anUnreviewedProductIsHiddenUntilAnOperatorVerifiesItWhateverItsCreatorIs() throws Exception {
        UUID creator = insertSupplier(false);
        UUID unreviewed = insertProduct(category, "Микрозелень " + token(), null, null, null, "KG", "[]", "UNREVIEWED", creator);
        UUID verified = insertProduct(category, "Салат " + token(), null, null, null, "KG", "[]", "VERIFIED", null);

        list("?categoryId=" + category).andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].id").value(verified.toString()))
                .andExpect(jsonPath("$.items[0].reviewStatus").value("VERIFIED"));
        get(unreviewed, "").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));

        // D-32: a published profile of the creator is not enough any more
        jdbc.update("update supplier set published_at = now() where id = ?", creator);
        list("?categoryId=" + category).andExpect(jsonPath("$.items", hasSize(1)));
        get(unreviewed, "").andExpect(status().isNotFound());

        jdbc.update("update product set review_status = 'VERIFIED' where id = ?", unreviewed);
        list("?categoryId=" + category).andExpect(jsonPath("$.items", hasSize(2)));
        get(unreviewed, "").andExpect(status().isOk()).andExpect(jsonPath("$.reviewStatus").value("VERIFIED"));
    }

    @Test
    void anArchivedProductIsHidden() throws Exception {
        UUID product = insertProduct(category, "Старый " + token(), null, null, null, "L", "[]", "VERIFIED", null);
        jdbc.update("update product set archived = true where id = ?", product);

        list("?categoryId=" + category).andExpect(jsonPath("$.items", hasSize(0)));
        get(product, "").andExpect(status().isNotFound());
    }

    @Test
    void anotherCafesPrivateOfferIsNeverCountedAndTheOwnOneIs() throws Exception {
        TestUser other = registerAndLogin("catalog-other");
        UUID otherOrg = createOrganization(other, "Other cafe", "CAFE");
        UUID product = insertProduct(category, "Товар " + token(), null, null, null, "L", "[]", "VERIFIED", null);
        insertLitre(publishedSupplier, product, "700.00", "PUBLISHED", null);
        insertLitre(publishedSupplier, product, "300.00", "PUBLISHED", otherOrg);

        // mine: only the public offer, the other café's private price is not even a trace
        list("?categoryId=" + category).andExpect(jsonPath("$.items[0].offers.count").value(1))
                .andExpect(jsonPath("$.items[0].offers.hasPrivate").value(false))
                .andExpect(jsonPath("$.items[0].offers.priceFrom.amount.amount").value("700.00"));
        get(product, "").andExpect(jsonPath("$.offers.count").value(1)).andExpect(jsonPath("$.offers.hasPrivate").value(false));
        // the other café sees its own private offer
        other.client().get(url(otherOrg, "?categoryId=" + category)).andExpect(jsonPath("$.items[0].offers.count").value(2))
                .andExpect(jsonPath("$.items[0].offers.hasPrivate").value(true))
                .andExpect(jsonPath("$.items[0].offers.priceFrom.amount.amount").value("300.00"));

        // a product with only the other café's private offer does not appear for onlyWithOffers
        UUID onlyPrivate = insertProduct(category, "Только чужой " + token(), null, null, null, "L", "[]", "VERIFIED", null);
        insertLitre(publishedSupplier, onlyPrivate, "300.00", "PUBLISHED", otherOrg);
        list("?categoryId=" + category + "&onlyWithOffers=true").andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void inZoneCountSaysYesNoAndUnknownApart() throws Exception {
        UUID zone = insertDeliveryZone("Зона " + token(), null, false);
        UUID otherZone = insertDeliveryZone("Зона " + token(), null, false);
        UUID branch = branchInZone(zone);
        UUID serving = insertSupplier(true);
        UUID notServing = insertSupplier(true);
        UUID noTerms = insertSupplier(true);
        insertTerms(serving, zone);
        insertTerms(notServing, otherZone);
        UUID product = insertProduct(category, "Товар " + token(), null, null, null, "L", "[]", "VERIFIED", null);
        for (UUID supplier : List.of(serving, notServing, noTerms)) {
            insertLitre(supplier, product, "1000.00", "PUBLISHED", null);
        }

        list("?categoryId=" + category + "&branchId=" + branch).andExpect(jsonPath("$.items[0].offers.count").value(3))
                .andExpect(jsonPath("$.items[0].offers.inZoneCount").value(1));
        list("?categoryId=" + category).andExpect(jsonPath("$.items[0].offers.inZoneCount").value(nullValue()));
        get(product, "?branchId=" + branch).andExpect(jsonPath("$.offers.inZoneCount").value(1));

        // a branch without a zone: nothing is known to be served
        UUID noZone = createBranch(owner, org, "Без зоны");
        list("?categoryId=" + category + "&branchId=" + noZone).andExpect(jsonPath("$.items[0].offers.inZoneCount").value(0));
    }

    // ------------------------------------------------------------------------------------------------ the card

    @Test
    void theCardHasTheAttributesAndTheirDefinitionsInTheLanguageOfTheRequest() throws Exception {
        String defs = """
                [{"key":"fat_percent","name":{"ru":"Жирность","kk":"Майлылығы"},"type":"NUMBER","unit":"%","options":null,
                  "filterable":true,"matchRelevant":true},
                 {"key":"treatment","name":{"ru":"Обработка","kk":"Өңдеу"},"type":"ENUM","unit":null,
                  "options":[{"value":"uht","label":{"ru":"ультрапастеризованное","kk":"ультрапастерленген"}}],
                  "filterable":true,"matchRelevant":false},
                 {"key":"organic","name":{"ru":"Органик"},"type":"BOOLEAN","unit":null,"options":null,
                  "filterable":false,"matchRelevant":false},
                 {"key":"origin","name":{"ru":"Происхождение"},"type":"TEXT","unit":null,"options":null,
                  "filterable":false,"matchRelevant":false}]""";
        UUID milkCategory = insertCategory("Молочные " + token(), defs);
        String kkName = "Сүт " + token();
        UUID milk = insertProduct(milkCategory, "Молоко " + token(), kkName, null, null, "L",
                "[{\"key\":\"fat_percent\",\"value\":\"3.20\"},{\"key\":\"treatment\",\"value\":\"uht\"},"
                        + "{\"key\":\"organic\",\"value\":\"true\"},{\"key\":\"origin\",\"value\":\"Алматы\"}]",
                "VERIFIED", null);
        jdbc.update("update product set description_ru = 'Описание', description_kk = 'Сипаттама' where id = ?", milk);

        get(milk, "").andExpect(status().isOk())
                .andExpect(jsonPath("$.categoryName").isNotEmpty())
                .andExpect(jsonPath("$.description").value("Описание"))
                .andExpect(jsonPath("$.attributes[0].key").value("fat_percent"))
                .andExpect(jsonPath("$.attributes[0].name").value("Жирность"))
                .andExpect(jsonPath("$.attributes[0].value").value("3.20"))
                .andExpect(jsonPath("$.attributes[0].display").value("3,2 %"))
                .andExpect(jsonPath("$.attributes[1].display").value("ультрапастеризованное"))
                .andExpect(jsonPath("$.attributes[2].display").value("да"))
                .andExpect(jsonPath("$.attributes[3].display").value("Алматы"))
                .andExpect(jsonPath("$.attributeDefs", hasSize(4)))
                .andExpect(jsonPath("$.attributeDefs[0].type").value("NUMBER"))
                .andExpect(jsonPath("$.attributeDefs[0].unit").value("%"))
                .andExpect(jsonPath("$.attributeDefs[0].options").value(nullValue()))
                .andExpect(jsonPath("$.attributeDefs[0].filterable").value(true))
                .andExpect(jsonPath("$.attributeDefs[1].options[0].label").value("ультрапастеризованное"))
                .andExpect(jsonPath("$.offers.count").value(0))
                .andExpect(jsonPath("$.offers.priceFrom").value(nullValue()));

        ApiClient kazakh = owner.client().copyOfSession().withHeader("Accept-Language", "kk");
        kazakh.get(url(org, "/" + milk)).andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value(kkName))
                .andExpect(jsonPath("$.description").value("Сипаттама"))
                .andExpect(jsonPath("$.attributes[0].name").value("Майлылығы"))
                .andExpect(jsonPath("$.attributes[0].display").value("3,2 %"))
                .andExpect(jsonPath("$.attributes[1].display").value("ультрапастерленген"))
                .andExpect(jsonPath("$.attributes[2].display").value("иә"))
                .andExpect(jsonPath("$.attributeDefs[0].name").value("Майлылығы"));
    }

    @Test
    void aMissingProductAndABranchThatIsNotMineAreNotFound() throws Exception {
        UUID product = insertProduct(category, "Товар " + token(), null, null, null, "L", "[]", "VERIFIED", null);
        get(UUID.randomUUID(), "").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        get(product, "?branchId=" + UUID.randomUUID()).andExpect(status().isNotFound());
        get(product, "").andExpect(status().isOk());
    }

    // ------------------------------------------------------------------------------------------------ isolation

    @Test
    void anotherCafeCannotReadMyCatalogPathOrUseMyBranch() throws Exception {
        TestUser other = registerAndLogin("catalog-intruder");
        UUID otherOrg = createOrganization(other, "Other cafe", "CAFE");
        UUID myBranch = createBranch(owner, org, "Мой филиал");
        UUID otherBranch = createBranch(other, otherOrg, "Чужой филиал");
        UUID product = insertProduct(category, "Товар " + token(), null, null, null, "L", "[]", "VERIFIED", null);

        // my orgId in the path
        other.client().get(url(org, "")).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        other.client().get(url(org, "/" + product)).andExpect(status().isNotFound());
        // the other café's branch through my orgId, and my branch through the other café's orgId (IDOR)
        owner.client().get(url(org, "?branchId=" + otherBranch)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        owner.client().get(url(org, "/" + product + "?branchId=" + otherBranch)).andExpect(status().isNotFound());
        other.client().get(url(otherOrg, "?branchId=" + myBranch)).andExpect(status().isNotFound());
        other.client().get(url(otherOrg, "/" + product + "?branchId=" + myBranch)).andExpect(status().isNotFound());
        // the own branch works
        owner.client().get(url(org, "?branchId=" + myBranch)).andExpect(status().isOk());
    }

    @Test
    void anArchivedBranchOfMineStillWorks() throws Exception {
        createBranch(owner, org, "Основной");
        UUID second = createBranch(owner, org, "Второй");
        owner.client().post("/api/organizations/" + org + "/branches/" + second + "/archive", null).andExpect(status().isOk());

        owner.client().get(url(org, "?branchId=" + second)).andExpect(status().isOk());
    }

    @Test
    void aSupplierOrganizationHasNoCatalog() throws Exception {
        TestUser supplier = registerAndLogin("catalog-supplier");
        UUID supplierOrg = createOrganization(supplier, "Supplier", "SUPPLIER");
        UUID product = insertProduct(category, "Товар " + token(), null, null, null, "L", "[]", "VERIFIED", null);

        supplier.client().get(url(supplierOrg, "")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        supplier.client().get(url(supplierOrg, "/" + product)).andExpect(status().isNotFound());
    }

    @Test
    void anonymousIsUnauthenticatedAndAMemberMayRead() throws Exception {
        newClient().get(url(org, "")).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        TestUser member = registerAndLogin("catalog-member");
        owner.client().post("/api/organizations/" + org + "/members", Map.of("email", member.email(), "role", "MEMBER"))
                .andExpect(status().isCreated());
        UUID product = insertProduct(category, "Товар " + token(), null, null, null, "L", "[]", "VERIFIED", null);
        member.client().get(url(org, "?categoryId=" + category)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)));
        member.client().get(url(org, "/" + product)).andExpect(status().isOk());
    }

    // ------------------------------------------------------------------------------------------------ helpers

    private ResultActions list(String query) throws Exception {
        return owner.client().get(url(org, query));
    }

    private ResultActions get(UUID product, String query) throws Exception {
        return owner.client().get(url(org, "/" + product + query));
    }

    private static String url(UUID organization, String tail) {
        return "/api/organizations/" + organization + "/catalog/products" + tail;
    }

    /** Latin letters and digits only, so that a search for it cannot hit another test's data. */
    private static String token() {
        return "zq" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    private UUID branchInZone(UUID zone) throws Exception {
        ResultActions created = owner.client().post("/api/organizations/" + org + "/branches",
                Map.of("name", "Филиал " + token(), "address", Map.of("city", "ALMATY", "street", "ул. Абая", "building", "10"),
                        "deliveryZoneId", zone));
        created.andExpect(status().isCreated());
        return UUID.fromString(com.jayway.jsonpath.JsonPath.read(body(created), "$.id"));
    }

    private UUID insertCategory(String nameRu, String attributeDefs) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into category (id, slug, name_ru, attribute_defs, created_at, updated_at, version) "
                + "values (?, ?, ?, cast(? as jsonb), now(), now(), 0)", id, "c-" + id, nameRu, attributeDefs);
        return id;
    }

    private UUID insertSupplier(boolean published) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into supplier (id, name, published_at, source_kind, created_at, updated_at, version) "
                + "values (?, ?, " + (published ? "now()" : "null") + ", 'OPERATOR', now(), now(), 0)", id, "Поставщик " + id);
        return id;
    }

    private UUID insertProduct(UUID categoryId, String nameRu, String nameKk, String brand, String synonyms, String baseUnit,
            String attributes, String reviewStatus, UUID creator) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into product (id, category_id, name_ru, name_kk, brand, synonyms, base_unit, attributes, "
                + "review_status, created_by_supplier_id, created_at, updated_at, version) "
                + "values (?, ?, ?, ?, ?, ?, ?, cast(? as jsonb), ?, ?, now(), now(), 0)",
                id, categoryId, nameRu, nameKk, brand, synonyms, baseUnit, attributes, reviewStatus, creator);
        return id;
    }

    /** A pack of one litre priced per pack: the simplest offer of a product counted in litres. */
    private UUID insertLitre(UUID supplier, UUID product, String price, String status, UUID privateFor) {
        return insertOffer(supplier, product, 1, "1", "L", price, "PACK", status, privateFor);
    }

    /**
     * An offer whose pack holds {@code innerCount} items of {@code content} {@code contentUnit} each, priced
     * {@code per} (PACK or a unit). A {@code null} price is unknown. {@code privateFor} makes it a private offer of that café.
     */
    private UUID insertOffer(UUID supplier, UUID product, int innerCount, String content, String contentUnit, String price,
            String per, String status, UUID privateFor) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into offer (id, supplier_id, product_id, title, pack_kind, pack_inner_count, pack_content_value, "
                + "pack_content_unit, price_amount, price_currency, price_per, price_status, status, visibility, "
                + "private_for_organization_id, source_kind, created_at, updated_at, version) "
                + "values (?, ?, ?, 'Предложение', 'BOX', ?, cast(? as numeric), ?, cast(? as numeric), ?, ?, ?, ?, ?, ?, 'SUPPLIER', "
                + "now(), now(), 0)", id, supplier, product, innerCount, content, contentUnit, price,
                price == null ? null : "KZT", per, price == null ? "UNKNOWN" : "FROM_SOURCE", status,
                privateFor == null ? "PUBLIC" : "PRIVATE", privateFor);
        return id;
    }

    /** The supplier fills in its delivery terms and names one zone. */
    private void insertTerms(UUID supplier, UUID zone) {
        jdbc.update("insert into delivery_terms (supplier_id, source_kind, created_at, updated_at, version) "
                + "values (?, 'OPERATOR', now(), now(), 0)", supplier);
        jdbc.update("insert into delivery_zone_terms (id, supplier_id, zone_id) values (?, ?, ?)", UUID.randomUUID(), supplier, zone);
    }
}
