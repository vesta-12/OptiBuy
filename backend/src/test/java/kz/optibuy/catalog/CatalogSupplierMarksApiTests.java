package kz.optibuy.catalog;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;

/**
 * D-35: the black list hides a supplier from the café everywhere in the catalog but its own profile, "only my suppliers"
 * really filters, and the similar products of a product. The marks are the café's alone: another café keeps seeing everything.
 */
class CatalogSupplierMarksApiTests extends CatalogApiTestSupport {

    private static final String DAIRY = "[{\"key\":\"fat_percent\",\"name\":{\"ru\":\"Жирность\"},\"type\":\"NUMBER\",\"unit\":\"%\","
            + "\"options\":null,\"filterable\":true,\"matchRelevant\":true}]";

    private String token;
    private UUID category;
    private UUID zone;
    private UUID branch;
    private UUID kept;
    private UUID blocked;

    @BeforeEach
    void setUp() throws Exception {
        startCafe("marks-catalog-owner");
        token = token();
        category = insertCategory("Категория " + token, DAIRY);
        zone = insertDeliveryZone("Зона " + token, null, false);
        branch = branchInZone(zone);
        kept = insertSupplier("Альфа " + token, true);
        blocked = insertSupplier("Бета " + token, true);
    }

    private UUID product(String name, String brand, String fat, String unit, String reviewStatus) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into product (id, category_id, name_ru, brand, base_unit, attributes, review_status, created_by_supplier_id, "
                + "created_at, updated_at, version) values (?, ?, ?, ?, ?, cast(? as jsonb), ?, ?, now(), now(), 0)", id, category, name,
                brand, unit, fat == null ? "[]" : "[{\"key\":\"fat_percent\",\"value\":\"" + fat + "\"}]", reviewStatus,
                "UNREVIEWED".equals(reviewStatus) ? kept : null);
        return id;
    }

    private UUID product(String name, String brand, String fat) {
        return product(name, brand, fat, "KG", "VERIFIED");
    }

    private void put(UUID supplier, String mark) throws Exception {
        owner.client().send(HttpMethod.PUT, "/api/organizations/" + org + "/supplier-marks/" + supplier, Map.of("mark", mark))
                .andExpect(status().isOk());
    }

    // ------------------------------------------------------------------------------------------------ the black list

    @Test
    void aBlockedSupplierIsHiddenEverywhereButItsProfileOpensAndAnotherCafeStillSeesIt() throws Exception {
        UUID both = product("Товар а " + token, null, null, "L", "VERIFIED");
        UUID onlyBlocked = product("Товар б " + token, null, null, "L", "VERIFIED");
        UUID cheap = insertLitre(blocked, both, "100.00");
        UUID dear = insertLitre(kept, both, "900.00");
        insertLitre(blocked, onlyBlocked, "50.00");
        TestUser other = registerAndLogin("marks-catalog-other");
        UUID otherOrg = createOrganization(other, "Other cafe", "CAFE");

        put(blocked, "BLOCKED");

        get("/products?categoryId=" + category + "&branchId=" + branch).andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.items[?(@.id == '" + both + "')].offers.count").value(1))
                .andExpect(jsonPath("$.items[?(@.id == '" + both + "')].offers.priceFrom.offerId").value(dear.toString()))
                .andExpect(jsonPath("$.items[?(@.id == '" + onlyBlocked + "')].offers.count").value(0));
        get("/products?categoryId=" + category + "&onlyWithOffers=true").andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].id").value(both.toString()));
        get("/products/" + both).andExpect(status().isOk()).andExpect(jsonPath("$.offers.count").value(1));
        get("/products/" + both + "/offers").andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].id").value(dear.toString()));
        get("/offers/" + cheap).andExpect(status().isNotFound());
        get("/suppliers?q=" + token).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].supplier.id").value(kept.toString()));
        // by a direct link the profile opens, to take the supplier off the list again; its offers stay hidden
        get("/suppliers/" + blocked).andExpect(status().isOk()).andExpect(jsonPath("$.supplier.id").value(blocked.toString()));
        get("/suppliers/" + blocked + "/offers").andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(0)));

        // another café keeps seeing the supplier and its offers
        other.client().get(catalogUrl(otherOrg, "/products/" + both + "/offers")).andExpect(jsonPath("$.items", hasSize(2)));
        other.client().get(catalogUrl(otherOrg, "/suppliers?q=" + token)).andExpect(jsonPath("$.totalElements").value(2));

        // taking it off the list brings everything back
        owner.client().delete("/api/organizations/" + org + "/supplier-marks/" + blocked).andExpect(status().isOk());
        get("/products/" + both + "/offers").andExpect(jsonPath("$.items", hasSize(2)));
        get("/suppliers?q=" + token).andExpect(jsonPath("$.totalElements").value(2));
    }

    // ------------------------------------------------------------------------------------------------ only my suppliers

    @Test
    void onlyMySuppliersKeepsTheSuppliersOnTheListOfTheCafe() throws Exception {
        UUID withMine = product("Товар а " + token, null, null, "L", "VERIFIED");
        UUID withoutMine = product("Товар б " + token, null, null, "L", "VERIFIED");
        UUID mineOffer = insertLitre(kept, withMine, "900.00");
        insertLitre(blocked, withMine, "100.00");
        insertLitre(blocked, withoutMine, "100.00");

        // nothing marked: nothing is "mine"
        get("/products?categoryId=" + category + "&onlyMySuppliers=true").andExpect(jsonPath("$.totalElements").value(0));
        get("/suppliers?q=" + token + "&onlyMySuppliers=true").andExpect(jsonPath("$.totalElements").value(0));

        put(kept, "MINE");

        get("/products?categoryId=" + category + "&onlyMySuppliers=true").andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].id").value(withMine.toString()))
                .andExpect(jsonPath("$.items[0].offers.count").value(1));
        get("/products/" + withMine + "/offers?onlyMySuppliers=true").andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].id").value(mineOffer.toString()))
                .andExpect(jsonPath("$.items[0].supplier.isMySupplier").value(true));
        get("/products/" + withMine + "/offers").andExpect(jsonPath("$.items", hasSize(2)));
        get("/suppliers?q=" + token + "&onlyMySuppliers=true").andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].supplier.id").value(kept.toString()))
                .andExpect(jsonPath("$.items[0].mine").value(true))
                .andExpect(jsonPath("$.items[0].supplier.isMySupplier").value(true));
        get("/suppliers?q=" + token).andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.items[?(@.supplier.id == '" + blocked + "')].mine").value(false));
        get("/suppliers/" + kept).andExpect(jsonPath("$.supplier.isMySupplier").value(true));
    }

    @Test
    void theMarksOfOneCafeDoNotFilterAnother() throws Exception {
        UUID product = product("Товар " + token, null, null, "L", "VERIFIED");
        insertLitre(kept, product, "900.00");
        TestUser other = registerAndLogin("marks-catalog-other2");
        UUID otherOrg = createOrganization(other, "Other cafe", "CAFE");
        put(kept, "MINE");

        other.client().get(catalogUrl(otherOrg, "/products?categoryId=" + category + "&onlyMySuppliers=true"))
                .andExpect(jsonPath("$.totalElements").value(0));
        other.client().get(catalogUrl(otherOrg, "/suppliers?q=" + token))
                .andExpect(jsonPath("$.items[0].mine").value(false));
    }

    // ------------------------------------------------------------------------------------------------ similar products

    @Test
    void similarProductsAreTheSameKindOfProductOfAnotherBrandWithOffersTheCafeMaySee() throws Exception {
        UUID wanted = product("Сметана 20 % 400 г", "Ферма Алатау " + token, "20");
        UUID bestMatch = product("Сметана 20 % 350 г", "Зелёный луг " + token, "20");
        UUID bySameName = product("Сметана 20 %", "Простор " + token, "20");
        UUID otherFat = product("Сметана 15 % 400 г", "Зелёный луг " + token, "15");
        UUID milk = product("Творожок " + token, "Ферма Алатау " + token, "3.2");
        UUID noOffers = product("Сметана 20 % 200 г", "Без предложений " + token, "20");
        UUID onlyBlocked = product("Сметана 20 % 500 г", "Только блок " + token, "20");
        UUID unreviewed = product("Сметана 20 % 300 г", "Новый " + token, "20", "KG", "UNREVIEWED");
        UUID otherUnit = product("Сметана 20 % 1 л", "Литровая " + token, "20", "L", "VERIFIED");
        for (UUID product : new UUID[] {wanted, bestMatch, bySameName, otherFat, milk, unreviewed, otherUnit}) {
            insertLitre(kept, product, "900.00");
        }
        insertLitre(blocked, onlyBlocked, "100.00");
        insertLitre(blocked, bySameName, "100.00");

        put(blocked, "BLOCKED");

        get("/products/" + wanted + "/similar?branchId=" + branch).andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                // the same score (the same words, the same fat): then by name
                .andExpect(jsonPath("$[0].id").value(bySameName.toString()))
                .andExpect(jsonPath("$[1].id").value(bestMatch.toString()))
                .andExpect(jsonPath("$[1].brand").value("Зелёный луг " + token))
                .andExpect(jsonPath("$[0].offers.count").value(1))
                .andExpect(jsonPath("$[1].offers.count").value(1));
        get("/products/" + wanted + "/similar?size=1").andExpect(jsonPath("$", hasSize(1)));
        get("/products/" + wanted + "/similar").andExpect(jsonPath("$[*].id", not(hasItem(wanted.toString()))))
                .andExpect(jsonPath("$[*].id", not(hasItem(milk.toString()))))
                .andExpect(jsonPath("$[*].id", not(hasItem(otherFat.toString()))))
                .andExpect(jsonPath("$[*].id", not(hasItem(noOffers.toString()))))
                .andExpect(jsonPath("$[*].id", not(hasItem(onlyBlocked.toString()))))
                .andExpect(jsonPath("$[*].id", not(hasItem(unreviewed.toString()))))
                .andExpect(jsonPath("$[*].id", not(hasItem(otherUnit.toString()))));
    }

    @Test
    void similarProductsRefuseAnUnknownProductAndABadSizeAndCutTheSizeAtTwelve() throws Exception {
        UUID wanted = product("Сметана 20 % 400 г", "Ферма " + token, "20");
        insertLitre(kept, wanted, "900.00");
        for (int i = 0; i < 14; i++) {
            insertLitre(kept, product("Сметана 20 % " + (100 + i) + " г", "Бренд" + i + " " + token, "20"), "900.00");
        }

        get("/products/" + UUID.randomUUID() + "/similar").andExpect(status().isNotFound());
        get("/products/" + product("Скрытый " + token, null, null, "KG", "UNREVIEWED") + "/similar").andExpect(status().isNotFound());
        get("/products/" + wanted + "/similar?size=0").andExpect(status().isBadRequest());
        get("/products/" + wanted + "/similar?size=50").andExpect(jsonPath("$", hasSize(12)));
        get("/products/" + wanted + "/similar").andExpect(jsonPath("$", hasSize(8)));
        get("/products/" + wanted + "/similar?size=3").andExpect(jsonPath("$", hasSize(3)));
    }
}
