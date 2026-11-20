package kz.optibuy.catalog;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

import kz.optibuy.ApiClient;

/**
 * The offers of a café's catalog (M-03, F-CAT-02, F-CAT-03; C-02, C-03, C-05). Offers have no write API for a café, so
 * they are seeded by SQL.
 */
class CatalogOffersApiTests extends CatalogApiTestSupport {

    private UUID category;
    private UUID supplier;
    private UUID milk;

    @BeforeEach
    void setUp() throws Exception {
        startCafe("offers-owner");
        category = insertCategory("Категория " + token(), "[]");
        supplier = insertSupplier(true);
        milk = insertProduct(category, "Молоко " + token(), "L");
    }

    // ------------------------------------------------------------------------------------------------ the price

    @Test
    void unitPriceIsCountedInTheBaseUnitOfTheProduct() throws Exception {
        // 6 x 1 L for 9000 a pack: 1500 per litre
        UUID crate = insertOffer(supplier, milk, 6, "1", "L", "9000.00", "PACK", "PUBLISHED", null);
        // 1.10 per millilitre in a pack of 1000 ML: 1100 per litre
        UUID perMl = insertOffer(supplier, milk, 1, "1000", "ML", "1.10", "ML", "PUBLISHED", null);

        get("/offers/" + crate).andExpect(status().isOk())
                .andExpect(jsonPath("$.price.amount.amount").value("9000.00"))
                .andExpect(jsonPath("$.price.per").value("PACK"))
                .andExpect(jsonPath("$.unitPrice.amount.amount").value("1500.00"))
                .andExpect(jsonPath("$.unitPrice.amount.currency").value("KZT"))
                .andExpect(jsonPath("$.unitPrice.per").value("L"))
                .andExpect(jsonPath("$.pack.innerCount").value(6))
                .andExpect(jsonPath("$.pack.content.unit").value("L"));
        get("/offers/" + perMl).andExpect(jsonPath("$.unitPrice.amount.amount").value("1100.00"))
                .andExpect(jsonPath("$.unitPrice.per").value("L"));
    }

    @Test
    void theSaleUnitSaysHowTheOfferIsSoldAndWhatOneUnitCosts() throws Exception {
        UUID crate = insertOffer(supplier, milk, 6, "1.5", "L", "9000.00", "PACK", "PUBLISHED", null);
        UUID perLitre = insertOffer(supplier, milk, 6, "1", "L", "1500.00", "L", "PUBLISHED", null);
        UUID unknown = insertLitre(supplier, milk, null);
        UUID weighed = insertOffer(supplier, milk, 1, "25", "KG", "190.00", "KG", "PUBLISHED", null);
        jdbc.update("update offer set sold_by_weight = true, weight_step = 0.500, weight_min = 1.000 where id = ?", weighed);

        get("/offers/" + crate).andExpect(status().isOk())
                .andExpect(jsonPath("$.saleUnit.kind").value("PACK"))
                .andExpect(jsonPath("$.saleUnit.label").value("6 × 1,5 л"))
                .andExpect(jsonPath("$.saleUnit.step").doesNotExist())
                .andExpect(jsonPath("$.saleUnitPrice.amount").value("9000.00"));
        get("/offers/" + perLitre).andExpect(jsonPath("$.saleUnitPrice.amount").value("9000.00"));
        get("/offers/" + unknown).andExpect(jsonPath("$.saleUnitPrice").value(nullValue()));
        get("/offers/" + weighed).andExpect(jsonPath("$.saleUnit.kind").value("WEIGHT"))
                .andExpect(jsonPath("$.saleUnit.unit").value("KG"))
                .andExpect(jsonPath("$.saleUnit.step").value("0.5"))
                .andExpect(jsonPath("$.saleUnit.min").value("1"))
                .andExpect(jsonPath("$.saleUnit.label").value("кг"))
                .andExpect(jsonPath("$.saleUnitPrice.amount").value("190.00"));
    }

    @Test
    void anUnknownPriceHasNoUnitPriceAndIsNeverZero() throws Exception {
        UUID unknown = insertLitre(supplier, milk, null);
        // a price per kilogram on a product counted in litres does not convert: known price, no unit price
        UUID kilo = insertOffer(supplier, milk, 1, "1", "KG", "100.00", "PACK", "PUBLISHED", null);

        get("/offers/" + unknown).andExpect(jsonPath("$.price.amount").value(nullValue()))
                .andExpect(jsonPath("$.price.per").value("PACK"))
                .andExpect(jsonPath("$.unitPrice").value(nullValue()))
                .andExpect(jsonPath("$.priceStatus").value("UNKNOWN"));
        get("/offers/" + kilo).andExpect(jsonPath("$.price.amount.amount").value("100.00"))
                .andExpect(jsonPath("$.unitPrice").value(nullValue()));
    }

    @Test
    void aPricePastItsValidUntilDateNeedsAnUpdate() throws Exception {
        UUID stale = insertLitre(supplier, milk, "1000.00");
        UUID fresh = insertLitre(supplier, milk, "1000.00");
        UUID expiredButUnknown = insertLitre(supplier, milk, null);
        jdbc.update("update offer set price_valid_until = current_date - 3, price_status = 'CONFIRMED_BY_SUPPLIER' where id = ?", stale);
        jdbc.update("update offer set price_valid_until = current_date + 3, price_status = 'CONFIRMED_BY_SUPPLIER' where id = ?", fresh);
        jdbc.update("update offer set price_valid_until = current_date - 3 where id = ?", expiredButUnknown);

        get("/offers/" + stale).andExpect(jsonPath("$.priceStatus").value("NEEDS_UPDATE"))
                .andExpect(jsonPath("$.priceValidUntil").isNotEmpty());
        get("/offers/" + fresh).andExpect(jsonPath("$.priceStatus").value("CONFIRMED_BY_SUPPLIER"));
        // there is no price to update
        get("/offers/" + expiredButUnknown).andExpect(jsonPath("$.priceStatus").value("UNKNOWN"));
    }

    @Test
    void theOfferShowsWhatTheSupplierSaidAndWhatTheCategoryCallsIt() throws Exception {
        UUID withDefs = insertCategory("Молочные " + token(), """
                [{"key":"fat_percent","name":{"ru":"Жирность","kk":"Майлылығы"},"type":"NUMBER","unit":"%","options":null,
                  "filterable":true,"matchRelevant":true}]""");
        UUID product = insertProduct(withDefs, "Молоко " + token(), "L");
        UUID offer = insertLitre(supplier, product, "1000.00");
        jdbc.update("update product set brand = 'Алатау' where id = ?", product);   // D-34: the offer shows the brand of its product
        jdbc.update("""
                update offer set attributes = '[{"key":"fat_percent","value":"3.20"}]',
                  match_status = 'NEEDS_CONFIRMATION',
                  match_differences = '[{"key":"fat_percent","name":"Жирность","expected":"3.2","actual":"2.5"}]',
                  availability = 'CONFIRMED', availability_updated_at = now(), price_updated_at = now(), source_label = 'Прайс',
                  is_demo = true
                where id = ?""", offer);

        get("/offers/" + offer).andExpect(status().isOk())
                .andExpect(jsonPath("$.imageUrl").value(nullValue()))
                .andExpect(jsonPath("$.productId").value(product.toString()))
                .andExpect(jsonPath("$.brand").value("Алатау"))
                .andExpect(jsonPath("$.attributes[0].name").value("Жирность"))
                .andExpect(jsonPath("$.attributes[0].display").value("3,2 %"))
                .andExpect(jsonPath("$.match.status").value("NEEDS_CONFIRMATION"))
                .andExpect(jsonPath("$.match.differences[0].key").value("fat_percent"))
                .andExpect(jsonPath("$.match.differences[0].actual").value("2.5"))
                .andExpect(jsonPath("$.availability").value("CONFIRMED"))
                .andExpect(jsonPath("$.availabilityUpdatedAt").isNotEmpty())
                .andExpect(jsonPath("$.priceUpdatedAt").isNotEmpty())
                .andExpect(jsonPath("$.source.kind").value("SUPPLIER"))
                .andExpect(jsonPath("$.source.label").value("Прайс"))
                .andExpect(jsonPath("$.visibility").value("PUBLIC"))
                .andExpect(jsonPath("$.isDemo").value(true))
                .andExpect(jsonPath("$.supplier.id").value(supplier.toString()))
                .andExpect(jsonPath("$.supplier.isMySupplier").value(false))
                .andExpect(jsonPath("$.supplier.isPrivateRecord").value(false));

        // the picture of the offer is the picture of its product
        jdbc.update("update product set image_url = '/media/products/milk.jpg' where id = ?", product);
        get("/offers/" + offer).andExpect(jsonPath("$.imageUrl").value("/media/products/milk.jpg"));

        ApiClient kazakh = owner.client().copyOfSession().withHeader("Accept-Language", "kk");
        kazakh.get(catalogUrl(org, "/offers/" + offer)).andExpect(jsonPath("$.attributes[0].name").value("Майлылығы"));

        // an offer that is not matched has no match and no unit price
        UUID unmatched = insertLitre(supplier, milk, "1000.00");
        jdbc.update("update offer set product_id = null where id = ?", unmatched);
        get("/offers/" + unmatched).andExpect(jsonPath("$.productId").value(nullValue()))
                .andExpect(jsonPath("$.match").value(nullValue())).andExpect(jsonPath("$.unitPrice").value(nullValue()));
    }

    // ------------------------------------------------------------------------------------------------ the list

    @Test
    void sortsByUnitPriceWithUnknownPricesAndOtherDimensionsLast() throws Exception {
        UUID dear = insertLitre(supplier, milk, "1500.00");
        UUID cheap = insertLitre(supplier, milk, "1100.00");
        UUID unknown = insertLitre(supplier, milk, null);
        UUID kilo = insertOffer(supplier, milk, 1, "1", "KG", "50.00", "PACK", "PUBLISHED", null);

        // the default is the unit price
        list("").andExpect(status().isOk()).andExpect(jsonPath("$.items[*].id",
                contains(cheap.toString(), dear.toString(), kilo.toString(), unknown.toString())));
        list("?sort=unitPrice,desc").andExpect(jsonPath("$.items[*].id",
                contains(dear.toString(), cheap.toString(), kilo.toString(), unknown.toString())));
        list("?sort=unitPrice,asc&size=2&page=1").andExpect(jsonPath("$.items[*].id", contains(kilo.toString(), unknown.toString())))
                .andExpect(jsonPath("$.totalElements").value(4)).andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.page").value(1));
    }

    @Test
    void sortsBySupplierNameAndByPriceDateAndRefusesOtherFields() throws Exception {
        UUID zeta = insertSupplier("Ярмарка " + token(), true);
        UUID alpha = insertSupplier("Арай " + token(), true);
        UUID fromZeta = insertLitre(zeta, milk, "1000.00");
        UUID fromAlpha = insertLitre(alpha, milk, "1000.00");
        UUID neverUpdated = insertLitre(alpha, milk, "1000.00");
        jdbc.update("update offer set price_updated_at = now() - interval '2 days' where id = ?", fromZeta);
        jdbc.update("update offer set price_updated_at = now() - interval '1 day' where id = ?", fromAlpha);

        list("?sort=supplierName").andExpect(jsonPath("$.items[0].supplier.id").value(alpha.toString()))
                .andExpect(jsonPath("$.items[2].supplier.id").value(zeta.toString()));
        list("?sort=supplierName,desc").andExpect(jsonPath("$.items[0].supplier.id").value(zeta.toString()));
        list("?sort=priceUpdatedAt,desc").andExpect(jsonPath("$.items[*].id",
                contains(fromAlpha.toString(), fromZeta.toString(), neverUpdated.toString())));
        list("?sort=priceUpdatedAt,asc").andExpect(jsonPath("$.items[*].id",
                contains(fromZeta.toString(), fromAlpha.toString(), neverUpdated.toString())));

        list("?sort=price").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_SORT"));
        list("?sort=id").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_SORT"));
    }

    @Test
    void unsuitableOffersAreLeftOutUnlessAsked() throws Exception {
        UUID fine = insertLitre(supplier, milk, "1000.00");
        UUID unsuitable = insertLitre(supplier, milk, "900.00");
        UUID notMatched = insertLitre(supplier, milk, "1100.00");
        jdbc.update("update offer set match_status = 'EXACT' where id = ?", fine);
        jdbc.update("update offer set match_status = 'UNSUITABLE' where id = ?", unsuitable);

        list("").andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.items[*].id", contains(fine.toString(), notMatched.toString())));
        list("?includeUnsuitable=false").andExpect(jsonPath("$.totalElements").value(2));
        list("?includeUnsuitable=true").andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.items[0].id").value(unsuitable.toString()))
                .andExpect(jsonPath("$.items[0].match.status").value("UNSUITABLE"));
    }

    @Test
    void zoneCoverageSaysYesNoAndUnknownApartAndIsNullWithoutABranch() throws Exception {
        UUID zone = insertDeliveryZone("Зона " + token(), null, false);
        UUID otherZone = insertDeliveryZone("Зона " + token(), null, false);
        UUID branch = branchInZone(zone);
        UUID serving = insertSupplier(true);
        UUID notServing = insertSupplier(true);
        UUID noTerms = insertSupplier(true);
        insertTerms(serving, zone);
        insertTerms(notServing, otherZone);
        UUID yes = insertLitre(serving, milk, "1000.00");
        UUID no = insertLitre(notServing, milk, "1100.00");
        UUID unknown = insertLitre(noTerms, milk, "1200.00");

        list("?branchId=" + branch).andExpect(jsonPath("$.items[*].id", contains(yes.toString(), no.toString(), unknown.toString())))
                .andExpect(jsonPath("$.items[0].zoneCoverage").value("YES"))
                .andExpect(jsonPath("$.items[1].zoneCoverage").value("NO"))
                .andExpect(jsonPath("$.items[2].zoneCoverage").value("UNKNOWN"));
        get("/offers/" + yes + "?branchId=" + branch).andExpect(jsonPath("$.zoneCoverage").value("YES"));
        list("").andExpect(jsonPath("$.items[0].zoneCoverage").value(nullValue()));
        get("/offers/" + yes).andExpect(jsonPath("$.zoneCoverage").value(nullValue()));

        // a branch without a zone: nothing is known to be served
        UUID noZone = createBranch(owner, org, "Без зоны");
        list("?branchId=" + noZone).andExpect(jsonPath("$.items[0].zoneCoverage").value("UNKNOWN"));
    }

    @Test
    void onlyMySuppliersIsEmptyUntilRelationshipsExist() throws Exception {
        insertLitre(supplier, milk, "1000.00");

        list("?onlyMySuppliers=true").andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(0)))
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    // ------------------------------------------------------------------------------------------------ what a café may see

    @Test
    void offersOfAnUnpublishedSupplierAndUnpublishedOffersAreHidden() throws Exception {
        UUID hiddenSupplier = insertSupplier(false);
        UUID fromHidden = insertLitre(hiddenSupplier, milk, "100.00");
        UUID draft = insertOffer(supplier, milk, 1, "1", "L", "900.00", "PACK", "DRAFT", null);
        UUID archived = insertOffer(supplier, milk, 1, "1", "L", "900.00", "PACK", "ARCHIVED", null);
        UUID shown = insertLitre(supplier, milk, "800.00");

        list("").andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.items[0].id").value(shown.toString()));
        for (UUID hidden : new UUID[] {fromHidden, draft, archived}) {
            get("/offers/" + hidden).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        }
        get("/offers/" + shown).andExpect(status().isOk());

        jdbc.update("update supplier set published_at = now() where id = ?", hiddenSupplier);
        list("").andExpect(jsonPath("$.totalElements").value(2));
        get("/offers/" + fromHidden).andExpect(status().isOk());
    }

    @Test
    void anotherCafesPrivateOfferIsNeverListedAndTheOwnOneIsMarkedPrivate() throws Exception {
        TestUser other = registerAndLogin("offers-other");
        UUID otherOrg = createOrganization(other, "Other cafe", "CAFE");
        UUID publicOffer = insertLitre(supplier, milk, "700.00");
        UUID theirs = insertOffer(supplier, milk, 1, "1", "L", "300.00", "PACK", "PUBLISHED", otherOrg);
        UUID mine = insertOffer(supplier, milk, 1, "1", "L", "400.00", "PACK", "PUBLISHED", org);

        // mine: the public one and my own private one; the other café's is not even a trace
        list("").andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.items[0].id").value(mine.toString()))
                .andExpect(jsonPath("$.items[0].visibility").value("PRIVATE"))
                .andExpect(jsonPath("$.items[1].id").value(publicOffer.toString()))
                .andExpect(jsonPath("$.items[1].visibility").value("PUBLIC"));
        get("/offers/" + mine).andExpect(status().isOk()).andExpect(jsonPath("$.visibility").value("PRIVATE"));
        get("/offers/" + theirs).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        // the other café sees its own and not mine
        other.client().get(catalogUrl(otherOrg, "/products/" + milk + "/offers")).andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.items[0].id").value(theirs.toString()));
        other.client().get(catalogUrl(otherOrg, "/offers/" + mine)).andExpect(status().isNotFound());
        // the supplier's own offers list shows the same
        get("/suppliers/" + supplier + "/offers").andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test
    void aProductThatCafesMaySeeNotIsNotFoundForItsOffers() throws Exception {
        UUID creator = insertSupplier(false);
        UUID unreviewed = insertProduct(category, "Микрозелень " + token(), "KG", "UNREVIEWED", creator);
        insertOffer(creator, unreviewed, 1, "1", "KG", "500.00", "PACK", "PUBLISHED", null);
        UUID archived = insertProduct(category, "Старый " + token(), "L");
        jdbc.update("update product set archived = true where id = ?", archived);
        insertLitre(supplier, archived, "100.00");

        get("/products/" + unreviewed + "/offers").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        get("/products/" + archived + "/offers").andExpect(status().isNotFound());
        get("/products/" + UUID.randomUUID() + "/offers").andExpect(status().isNotFound());

        // D-32: the profile of the creator being published does not show the product; only an operator's decision does
        jdbc.update("update supplier set published_at = now() where id = ?", creator);
        get("/products/" + unreviewed + "/offers").andExpect(status().isNotFound());

        jdbc.update("update product set review_status = 'VERIFIED' where id = ?", unreviewed);
        get("/products/" + unreviewed + "/offers").andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void anOfferOfAProductHiddenFromCafesIsHiddenToo() throws Exception {
        UUID creator = insertSupplier(false);
        UUID unreviewed = insertProduct(category, "Микрозелень " + token(), "KG", "UNREVIEWED", creator);
        // an unreviewed product is hidden (D-32), and so is the offer of another supplier bound to it
        UUID offer = insertOffer(supplier, unreviewed, 1, "1", "KG", "500.00", "PACK", "PUBLISHED", null);

        get("/offers/" + offer).andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------------------------------------------ isolation

    @Test
    void anotherCafeCannotReadMyCatalogPathOrUseMyBranch() throws Exception {
        TestUser other = registerAndLogin("offers-intruder");
        UUID otherOrg = createOrganization(other, "Other cafe", "CAFE");
        UUID myBranch = createBranch(owner, org, "Мой филиал");
        UUID otherBranch = createBranch(other, otherOrg, "Чужой филиал");
        UUID offer = insertLitre(supplier, milk, "1000.00");

        // my orgId in the path
        other.client().get(catalogUrl(org, "/products/" + milk + "/offers")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        other.client().get(catalogUrl(org, "/offers/" + offer)).andExpect(status().isNotFound());
        // the other café's branch through my orgId, and my branch through the other café's orgId (IDOR)
        owner.client().get(catalogUrl(org, "/products/" + milk + "/offers?branchId=" + otherBranch)).andExpect(status().isNotFound());
        owner.client().get(catalogUrl(org, "/offers/" + offer + "?branchId=" + otherBranch)).andExpect(status().isNotFound());
        other.client().get(catalogUrl(otherOrg, "/products/" + milk + "/offers?branchId=" + myBranch)).andExpect(status().isNotFound());
        other.client().get(catalogUrl(otherOrg, "/offers/" + offer + "?branchId=" + myBranch)).andExpect(status().isNotFound());
        // the own branch works
        owner.client().get(catalogUrl(org, "/products/" + milk + "/offers?branchId=" + myBranch)).andExpect(status().isOk());
        owner.client().get(catalogUrl(org, "/offers/" + offer + "?branchId=" + myBranch)).andExpect(status().isOk());
    }

    @Test
    void aSupplierOrganizationHasNoCatalog() throws Exception {
        TestUser supplierUser = registerAndLogin("offers-supplier");
        UUID supplierOrg = createOrganization(supplierUser, "Supplier", "SUPPLIER");
        UUID offer = insertLitre(supplier, milk, "1000.00");

        supplierUser.client().get(catalogUrl(supplierOrg, "/products/" + milk + "/offers")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        supplierUser.client().get(catalogUrl(supplierOrg, "/offers/" + offer)).andExpect(status().isNotFound());
    }

    @Test
    void anonymousIsUnauthenticatedAndAMemberMayRead() throws Exception {
        UUID offer = insertLitre(supplier, milk, "1000.00");
        newClient().get(catalogUrl(org, "/products/" + milk + "/offers")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        newClient().get(catalogUrl(org, "/offers/" + offer)).andExpect(status().isUnauthorized());

        TestUser member = registerAndLogin("offers-member");
        owner.client().post("/api/organizations/" + org + "/members", Map.of("email", member.email(), "role", "MEMBER"))
                .andExpect(status().isCreated());
        member.client().get(catalogUrl(org, "/products/" + milk + "/offers")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)));
        member.client().get(catalogUrl(org, "/offers/" + offer)).andExpect(status().isOk());
    }

    // ------------------------------------------------------------------------------------------------ helpers

    private ResultActions list(String query) throws Exception {
        return get("/products/" + milk + "/offers" + query);
    }
}
