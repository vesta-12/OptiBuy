package kz.optibuy.procurement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

import kz.optibuy.IntegrationTestSupport;

/**
 * The need (cart) of a café (M-05; F-PRC-01..04, 06, 07; C-01, C-03, C-06, C-08, G-4, G-5). Products and suppliers
 * have no write API for a café, so they are seeded by SQL. The database is shared by all tests: every test makes its own
 * café, category, products and suppliers.
 */
class CartApiTests extends IntegrationTestSupport {

    private TestUser owner;
    private UUID org;
    private UUID zone;
    private UUID branch;
    private UUID category;
    private UUID publishedSupplier;
    private UUID milk;   // litres
    private UUID coffee; // kilograms
    private UUID lemons; // pieces

    @BeforeEach
    void setUp() throws Exception {
        owner = registerAndLogin("cart-owner");
        org = createOrganization(owner, "Cafe", "CAFE");
        zone = insertDeliveryZone("Зона " + UUID.randomUUID(), null, false);
        branch = createBranchInZone(owner, org, "Филиал", zone);
        category = insertCategory(null, "c-" + UUID.randomUUID(), "Категория " + UUID.randomUUID(), null, 0, "[]", false);
        publishedSupplier = insertSupplier(true);
        milk = insertProduct("Молоко " + UUID.randomUUID(), "Сүт", "L", "VERIFIED", null);
        coffee = insertProduct("Кофе " + UUID.randomUUID(), null, "KG", "VERIFIED", null);
        lemons = insertProduct("Лимоны " + UUID.randomUUID(), null, "PCS", "VERIFIED", null);
    }

    // ------------------------------------------------------------------------------------------------ the need

    @Test
    void aNeedIsCreatedWithoutABranchAndSaysWhatIsMissing() throws Exception {
        owner.client().post(carts(org), Map.of()).andExpect(status().isCreated())
                .andExpect(header().string("Location", startsWith(carts(org) + "/")))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.branch").value(nullValue()))
                .andExpect(jsonPath("$.title").value(nullValue()))
                .andExpect(jsonPath("$.items", empty()))
                .andExpect(jsonPath("$.constraints.supplierMode").value("ANY"))
                .andExpect(jsonPath("$.constraints.desiredDeliveryDate").value(nullValue()))
                .andExpect(jsonPath("$.constraints.selectedSupplierIds", empty()))
                .andExpect(jsonPath("$.constraints.excludedSupplierIds", empty()))
                .andExpect(jsonPath("$.constraints.maxSuppliers").value(nullValue()))
                .andExpect(jsonPath("$.missingForCalculation", contains("BRANCH", "DELIVERY_DATE", "ITEMS")))
                .andExpect(jsonPath("$.latestCalculation").value(nullValue()))
                .andExpect(jsonPath("$.purchaseId").value(nullValue()))
                .andExpect(jsonPath("$.repeatedFromPurchaseId").value(nullValue()))
                .andExpect(jsonPath("$.createdBy.id").value(owner.id().toString()))
                .andExpect(jsonPath("$.createdBy.displayName").value("User cart-owner"));
    }

    @Test
    void aNeedWithABranchTakesItsZoneAndNameIntoAccount() throws Exception {
        owner.client().post(carts(org), Map.of("branchId", branch, "title", "  Закупка на неделю  ")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.title").value("Закупка на неделю"))
                .andExpect(jsonPath("$.branch.id").value(branch.toString()))
                .andExpect(jsonPath("$.branch.name").value("Филиал"))
                .andExpect(jsonPath("$.branch.deliveryZoneId").value(zone.toString()))
                .andExpect(jsonPath("$.missingForCalculation", contains("DELIVERY_DATE", "ITEMS")));

        UUID noZone = createBranch(owner, org, "Без зоны");
        owner.client().post(carts(org), Map.of("branchId", noZone)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.branch.deliveryZoneId").value(nullValue()))
                .andExpect(jsonPath("$.missingForCalculation", contains("DELIVERY_ZONE", "DELIVERY_DATE", "ITEMS")));

        owner.client().post(carts(org), Map.of("title", "   ")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.title").value(nullValue()));
    }

    @Test
    void nothingIsMissingWhenBranchZoneDateAndItemsAreThere() throws Exception {
        UUID cart = createCart(Map.of("branchId", branch));
        constraints(cart, "2099-01-01", "ANY", List.of(), List.of(), null).andExpect(status().isOk());
        addItem(cart, catalogItem(milk, "10", "L")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.missingForCalculation", empty()));
    }

    @Test
    void anArchivedBranchCountsAsNoBranch() throws Exception {
        UUID cart = createCart(Map.of("branchId", branch));
        owner.client().post("/api/organizations/" + org + "/branches/" + branch + "/archive", null).andExpect(status().isOk());

        owner.client().get(cartUrl(cart)).andExpect(status().isOk())
                .andExpect(jsonPath("$.branch.id").value(branch.toString()))
                .andExpect(jsonPath("$.missingForCalculation[0]").value("BRANCH"));
    }

    @Test
    void anArchivedBranchCannotBeChosen() throws Exception {
        UUID second = createBranch(owner, org, "Второй");
        UUID cart = createCart(Map.of());
        owner.client().post("/api/organizations/" + org + "/branches/" + second + "/archive", null).andExpect(status().isOk());

        owner.client().post(carts(org), Map.of("branchId", second)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BRANCH_ARCHIVED"));
        owner.client().patch(cartUrl(cart), Map.of("branchId", second, "version", version(cart))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BRANCH_ARCHIVED"));
    }

    @Test
    void theTitleAndTheBranchAreChangedWithTheVersion() throws Exception {
        UUID second = createBranch(owner, org, "Второй");
        UUID cart = createCart(Map.of("branchId", branch, "title", "Старое"));
        long before = version(cart);

        owner.client().patch(cartUrl(cart), Map.of("title", "Новое", "version", before)).andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Новое"))
                .andExpect(jsonPath("$.branch.id").value(branch.toString()))
                .andExpect(jsonPath("$.version").value(before + 1));
        owner.client().patch(cartUrl(cart), Map.of("branchId", second, "version", before + 1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.branch.id").value(second.toString()))
                .andExpect(jsonPath("$.title").value("Новое"));
        owner.client().patch(cartUrl(cart), Map.of("title", "Новое", "version", before + 2)).andExpect(status().isOk());

        // null clears the branch and the title; a field that is not sent stays
        owner.client().send(HttpMethod.PATCH, cartUrl(cart), "{\"branchId\":null,\"title\":null,\"version\":" + version(cart) + "}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.branch").value(nullValue()))
                .andExpect(jsonPath("$.title").value(nullValue()))
                .andExpect(jsonPath("$.missingForCalculation[0]").value("BRANCH"));
    }

    @Test
    void aStaleVersionOfTheNeedIsAConflict() throws Exception {
        UUID cart = createCart(Map.of());
        long stale = version(cart);
        owner.client().patch(cartUrl(cart), Map.of("title", "Первое", "version", stale)).andExpect(status().isOk());

        owner.client().patch(cartUrl(cart), Map.of("title", "Второе", "version", stale)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));
        owner.client().patch(cartUrl(cart), Map.of("title", "Третье", "version", stale + 50)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));
        owner.client().patch(cartUrl(cart), Map.of("title", "Без версии")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        owner.client().get(cartUrl(cart)).andExpect(jsonPath("$.title").value("Первое"));
    }

    @Test
    void aNeedIsDeletedUnlessCheckedOut() throws Exception {
        UUID cart = createCart(Map.of());
        addItem(cart, catalogItem(milk, "10", "L")).andExpect(status().isCreated());

        owner.client().delete(cartUrl(cart)).andExpect(status().isNoContent());
        owner.client().get(cartUrl(cart)).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        owner.client().delete(cartUrl(cart)).andExpect(status().isNotFound());
        Integer rows = jdbc.queryForObject("select count(*) from cart_item where cart_id = ?", Integer.class, cart);
        assertThat(rows).isZero();
    }

    // ------------------------------------------------------------------------------------------------ the limits

    @Test
    void theLimitsAreReplacedAsAWhole() throws Exception {
        UUID excluded = insertSupplier(true);
        UUID cart = createCart(Map.of());
        long before = version(cart);

        constraints(cart, "2099-01-01", "SELECTED_ONLY", List.of(publishedSupplier), List.of(excluded), 3).andExpect(status().isOk())
                .andExpect(jsonPath("$.constraints.desiredDeliveryDate").value("2099-01-01"))
                .andExpect(jsonPath("$.constraints.supplierMode").value("SELECTED_ONLY"))
                .andExpect(jsonPath("$.constraints.selectedSupplierIds[0]").value(publishedSupplier.toString()))
                .andExpect(jsonPath("$.constraints.excludedSupplierIds[0]").value(excluded.toString()))
                .andExpect(jsonPath("$.constraints.maxSuppliers").value(3))
                .andExpect(jsonPath("$.version").value(before + 1));

        // the next PUT replaces everything: what is not sent is cleared
        owner.client().send(HttpMethod.PUT, cartUrl(cart) + "/constraints",
                Map.of("supplierMode", "MY_SUPPLIERS_ONLY", "version", before + 1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.constraints.desiredDeliveryDate").value(nullValue()))
                .andExpect(jsonPath("$.constraints.supplierMode").value("MY_SUPPLIERS_ONLY"))
                .andExpect(jsonPath("$.constraints.selectedSupplierIds", empty()))
                .andExpect(jsonPath("$.constraints.excludedSupplierIds", empty()))
                .andExpect(jsonPath("$.constraints.maxSuppliers").value(nullValue()));
    }

    @Test
    void todayInAlmatyIsAllowedAndThePastIsNot() throws Exception {
        UUID cart = createCart(Map.of());
        String today = LocalDate.now(ZoneId.of("Asia/Almaty")).toString();
        constraints(cart, today, "ANY", List.of(), List.of(), null).andExpect(status().isOk());

        constraints(cart, "2000-01-01", "ANY", List.of(), List.of(), null).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("desiredDeliveryDate"));
    }

    @Test
    void onlyPublishedSuppliersCanBeChosenOrExcluded() throws Exception {
        UUID unpublished = insertSupplier(false);
        UUID cart = createCart(Map.of());

        constraints(cart, null, "SELECTED_ONLY", List.of(publishedSupplier, unpublished), List.of(), null)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("selectedSupplierIds[1]"));
        constraints(cart, null, "ANY", List.of(), List.of(UUID.randomUUID()), null)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("excludedSupplierIds[0]"));
        constraints(cart, null, "ANY", List.of(), List.of(unpublished), null)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("excludedSupplierIds[0]"));
    }

    @Test
    void theNumberOfSuppliersIsFromOneToFifty() throws Exception {
        UUID cart = createCart(Map.of());
        for (int invalid : new int[] {0, -1, 51}) {
            constraints(cart, null, "ANY", List.of(), List.of(), invalid).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("maxSuppliers"));
        }
        constraints(cart, null, "ANY", List.of(), List.of(), 1).andExpect(status().isOk());
        constraints(cart, null, "ANY", List.of(), List.of(), 50).andExpect(status().isOk());
    }

    @Test
    void theChosenSuppliersGoWithTheModeThatUsesThem() throws Exception {
        UUID cart = createCart(Map.of());

        constraints(cart, null, "ANY", List.of(publishedSupplier), List.of(), null).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("selectedSupplierIds"));
        constraints(cart, null, "SELECTED_ONLY", List.of(), List.of(), null).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("selectedSupplierIds"));
        constraints(cart, null, "SELECTED_ONLY", List.of(publishedSupplier), List.of(publishedSupplier), null)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("excludedSupplierIds"));
        owner.client().send(HttpMethod.PUT, cartUrl(cart) + "/constraints",
                Map.of("supplierMode", "EVERYONE", "version", version(cart))).andExpect(status().isBadRequest());
    }

    @Test
    void aStaleVersionOfTheLimitsIsAConflict() throws Exception {
        UUID cart = createCart(Map.of());
        owner.client().send(HttpMethod.PUT, cartUrl(cart) + "/constraints",
                Map.of("supplierMode", "ANY", "version", version(cart) + 5)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));
    }

    // ------------------------------------------------------------------------------------------------ the items

    @Test
    void aCatalogItemTakesItsNameAndCategoryFromTheProductAndStartsWithEverythingOff() throws Exception {
        UUID cart = createCart(Map.of());
        long before = version(cart);

        addItem(cart, catalogItem(milk, "20", "L")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.version").value(before + 1))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].kind").value("CATALOG"))
                .andExpect(jsonPath("$.items[0].productId").value(milk.toString()))
                .andExpect(jsonPath("$.items[0].categoryId").value(category.toString()))
                .andExpect(jsonPath("$.items[0].quantity.value").value("20"))
                .andExpect(jsonPath("$.items[0].quantity.unit").value("L"))
                .andExpect(jsonPath("$.items[0].requiredBrands", empty()))
                .andExpect(jsonPath("$.items[0].requiredAttributes", empty()))
                .andExpect(jsonPath("$.items[0].allowAnalogs").value(false))
                .andExpect(jsonPath("$.items[0].allowOverbuy").value(false))
                .andExpect(jsonPath("$.items[0].maxOverbuy").value(nullValue()))
                .andExpect(jsonPath("$.items[0].note").value(nullValue()))
                .andExpect(jsonPath("$.items[0].coverage").value("NOT_CALCULATED"));
    }

    @Test
    void theNameOfACatalogItemFollowsTheLanguageOfTheRequest() throws Exception {
        UUID cart = createCart(Map.of());
        addItem(cart, catalogItem(milk, "5", "L")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.items[0].name").value(startsWith("Молоко")));

        owner.client().withHeader("Accept-Language", "kk");
        owner.client().get(cartUrl(cart)).andExpect(jsonPath("$.items[0].name").value("Сүт"));
        owner.client().withoutHeader("Accept-Language");
    }

    @Test
    void aFreeItemNeedsANameAndHasNoProduct() throws Exception {
        UUID cart = createCart(Map.of());
        Map<String, Object> item = new LinkedHashMap<>(m("kind", "CUSTOM", "name", "Сироп фундук 1 л",
                "quantity", m("value", "3", "unit", "L"), "note", "Нужен без красителей", "categoryId", category));
        addItem(cart, item).andExpect(status().isCreated())
                .andExpect(jsonPath("$.items[0].kind").value("CUSTOM"))
                .andExpect(jsonPath("$.items[0].productId").value(nullValue()))
                .andExpect(jsonPath("$.items[0].name").value("Сироп фундук 1 л"))
                .andExpect(jsonPath("$.items[0].categoryId").value(category.toString()))
                .andExpect(jsonPath("$.items[0].note").value("Нужен без красителей"))
                .andExpect(jsonPath("$.items[0].coverage").value("NOT_CALCULATED"));

        addItem(cart, m("kind", "CUSTOM", "quantity", m("value", "1", "unit", "KG"))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("name"));
        addItem(cart, m("kind", "CUSTOM", "name", "   ", "quantity", m("value", "1", "unit", "KG"))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("name"));
        addItem(cart, m("kind", "CUSTOM", "name", "Что-то", "productId", milk, "quantity", m("value", "1", "unit", "L")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("productId"));
        addItem(cart, m("kind", "CUSTOM", "name", "Что-то", "categoryId", UUID.randomUUID(), "quantity", m("value", "1", "unit", "L")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("categoryId"));
        addItem(cart, m("kind", "CATALOG", "quantity", m("value", "1", "unit", "L"))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("productId"));
    }

    @Test
    void theUnitMustMeasureTheSameThingAsTheProduct() throws Exception {
        UUID cart = createCart(Map.of());

        addItem(cart, catalogItem(milk, "500", "ML")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.items[0].quantity.unit").value("ML"));
        addItem(cart, catalogItem(coffee, "2", "L")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("quantity.unit"));
        addItem(cart, catalogItem(coffee, "500", "G")).andExpect(status().isCreated());
        addItem(cart, catalogItem(lemons, "2", "BUNCH")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("quantity.unit"));
        addItem(cart, catalogItem(lemons, "12", "PCS")).andExpect(status().isCreated());
    }

    @Test
    void aQuantityIsMoreThanZero() throws Exception {
        UUID cart = createCart(Map.of());
        for (String value : new String[] {"0", "-3"}) {
            addItem(cart, catalogItem(milk, value, "L")).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("quantity.value"));
        }
        addItem(cart, m("kind", "CATALOG", "productId", milk)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("quantity"));
        owner.client().get(cartUrl(cart)).andExpect(jsonPath("$.items", empty()));
    }

    @Test
    void theSameProductTwiceIsAConflictThatNamesTheExistingItem() throws Exception {
        UUID cart = createCart(Map.of());
        addItem(cart, catalogItem(milk, "20", "L")).andExpect(status().isCreated());
        String existing = JsonPath.read(body(owner.client().get(cartUrl(cart))), "$.items[0].id");

        addItem(cart, catalogItem(milk, "5", "L")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ITEM_ALREADY_IN_CART"))
                .andExpect(jsonPath("$.itemId").value(existing));
        owner.client().get(cartUrl(cart)).andExpect(jsonPath("$.items", hasSize(1)));
    }

    @Test
    void aFreeItemIsLinkedToTheCatalogAndKeepsItsQuantityAndLimits() throws Exception {
        UUID cart = createCart(Map.of());
        addItem(cart, m("kind", "CUSTOM", "name", "Молоко из магазина", "quantity", m("value", "8", "unit", "L"),
                "allowAnalogs", true, "note", "Только холодное")).andExpect(status().isCreated());
        UUID item = firstItem(cart);
        long before = version(cart);

        patchItem(cart, item, m("kind", "CATALOG", "productId", milk)).andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(before + 1))
                .andExpect(jsonPath("$.items[0].kind").value("CATALOG"))
                .andExpect(jsonPath("$.items[0].productId").value(milk.toString()))
                .andExpect(jsonPath("$.items[0].categoryId").value(category.toString()))
                .andExpect(jsonPath("$.items[0].name").value(startsWith("Молоко ")))
                .andExpect(jsonPath("$.items[0].quantity.value").value("8"))
                .andExpect(jsonPath("$.items[0].allowAnalogs").value(true))
                .andExpect(jsonPath("$.items[0].note").value("Только холодное"));

        // the way back is not possible
        patchItem(cart, item, m("kind", "CUSTOM")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("kind"));
        // and the product of a catalog item does not change
        patchItem(cart, item, m("productId", coffee)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("productId"));
    }

    @Test
    void linkingToAProductThatIsAlreadyInTheNeedIsAConflictAndAWrongUnitIsRefused() throws Exception {
        UUID cart = createCart(Map.of());
        addItem(cart, catalogItem(milk, "20", "L")).andExpect(status().isCreated());
        addItem(cart, m("kind", "CUSTOM", "name", "Ещё молоко", "quantity", m("value", "3", "unit", "L"))).andExpect(status().isCreated());
        addItem(cart, m("kind", "CUSTOM", "name", "Кофе какой-то", "quantity", m("value", "3", "unit", "L"))).andExpect(status().isCreated());
        List<String> ids = JsonPath.read(body(owner.client().get(cartUrl(cart))), "$.items[*].id");

        patchItem(cart, UUID.fromString(ids.get(1)), m("kind", "CATALOG", "productId", milk)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ITEM_ALREADY_IN_CART"))
                .andExpect(jsonPath("$.itemId").value(ids.get(0)));
        // litres do not fit a product counted in kilograms
        patchItem(cart, UUID.fromString(ids.get(2)), m("kind", "CATALOG", "productId", coffee)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("quantity.unit"));
        owner.client().get(cartUrl(cart)).andExpect(jsonPath("$.items[1].kind").value("CUSTOM"))
                .andExpect(jsonPath("$.items[2].kind").value("CUSTOM"));
    }

    @Test
    void substitutesAndExtraVolumeAreOffByDefaultAndChosenOnPurpose() throws Exception {
        UUID cart = createCart(Map.of());
        addItem(cart, catalogItem(milk, "20", "L")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.items[0].allowAnalogs").value(false))
                .andExpect(jsonPath("$.items[0].allowOverbuy").value(false));
        UUID item = firstItem(cart);

        patchItem(cart, item, m("allowAnalogs", true, "allowOverbuy", true, "maxOverbuy", m("value", "2", "unit", "L")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].allowAnalogs").value(true))
                .andExpect(jsonPath("$.items[0].allowOverbuy").value(true))
                .andExpect(jsonPath("$.items[0].maxOverbuy.value").value("2"))
                .andExpect(jsonPath("$.items[0].maxOverbuy.unit").value("L"));
        // the consent without a limit: no limit
        owner.client().send(HttpMethod.PATCH, cartUrl(cart) + "/items/" + item,
                "{\"maxOverbuy\":null,\"cartVersion\":" + version(cart) + "}").andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].allowOverbuy").value(true))
                .andExpect(jsonPath("$.items[0].maxOverbuy").value(nullValue()));
        // taking the consent back takes the limit with it
        patchItem(cart, item, m("maxOverbuy", m("value", "1", "unit", "ML"))).andExpect(status().isOk());
        patchItem(cart, item, m("allowOverbuy", false)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].allowOverbuy").value(false))
                .andExpect(jsonPath("$.items[0].maxOverbuy").value(nullValue()))
                .andExpect(jsonPath("$.items[0].allowAnalogs").value(true));
    }

    @Test
    void aLimitOfExtraVolumeNeedsTheConsentAndTheSameKindOfUnit() throws Exception {
        UUID cart = createCart(Map.of());

        addItem(cart, withFields(catalogItem(milk, "20", "L"), m("maxOverbuy", m("value", "2", "unit", "L"))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("maxOverbuy"));
        addItem(cart, withFields(catalogItem(milk, "20", "L"), m("allowOverbuy", true, "maxOverbuy", m("value", "2", "unit", "KG"))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("maxOverbuy.unit"));
        addItem(cart, withFields(catalogItem(milk, "20", "L"), m("allowOverbuy", true, "maxOverbuy", m("value", "0", "unit", "L"))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("maxOverbuy.value"));
        addItem(cart, withFields(catalogItem(milk, "20", "L"), m("allowOverbuy", true, "allowAnalogs", true,
                "maxOverbuy", m("value", "500", "unit", "ML")))).andExpect(status().isCreated())
                .andExpect(jsonPath("$.items[0].allowAnalogs").value(true))
                .andExpect(jsonPath("$.items[0].maxOverbuy.value").value("500"))
                .andExpect(jsonPath("$.items[0].maxOverbuy.unit").value("ML"));
        owner.client().get(cartUrl(cart)).andExpect(jsonPath("$.items", hasSize(1)));
    }

    @Test
    void brandsAttributesAndTheNoteAreKept() throws Exception {
        UUID cart = createCart(Map.of());
        addItem(cart, withFields(catalogItem(milk, "10", "L"), m("requiredBrands", List.of("Алатау", "Простоквашино"),
                "requiredAttributes", List.of(m("key", "fat_percent", "value", "3.2")), "note", "К утру")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.items[0].requiredBrands", contains("Алатау", "Простоквашино")))
                .andExpect(jsonPath("$.items[0].requiredAttributes[0].key").value("fat_percent"))
                .andExpect(jsonPath("$.items[0].requiredAttributes[0].value").value("3.2"))
                .andExpect(jsonPath("$.items[0].note").value("К утру"));

        patchItem(cart, firstItem(cart), m("requiredBrands", List.of(), "quantity", m("value", "30", "unit", "L")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].requiredBrands", empty()))
                .andExpect(jsonPath("$.items[0].requiredAttributes[0].key").value("fat_percent"))
                .andExpect(jsonPath("$.items[0].quantity.value").value("30"));
        patchItem(cart, firstItem(cart), m("requiredAttributes", List.of(m("key", "Bad Key", "value", "x"))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("requiredAttributes[0].key"));
        patchItem(cart, firstItem(cart), m("requiredBrands", List.of(" "))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("requiredBrands[0]"));
    }

    @Test
    void anItemIsRemovedAndTheWholeNeedIsReturned() throws Exception {
        UUID cart = createCart(Map.of());
        addItem(cart, catalogItem(milk, "20", "L")).andExpect(status().isCreated());
        addItem(cart, catalogItem(coffee, "5", "KG")).andExpect(status().isCreated());
        UUID first = firstItem(cart);
        long before = version(cart);

        owner.client().delete(cartUrl(cart) + "/items/" + first + "?cartVersion=" + before).andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].productId").value(coffee.toString()))
                .andExpect(jsonPath("$.version").value(before + 1));
        owner.client().delete(cartUrl(cart) + "/items/" + first + "?cartVersion=" + (before + 1)).andExpect(status().isNotFound());
        owner.client().delete(cartUrl(cart) + "/items/" + firstItem(cart) + "?cartVersion=" + before).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));
        owner.client().delete(cartUrl(cart) + "/items/" + firstItem(cart)).andExpect(status().isBadRequest());
        owner.client().delete(cartUrl(cart) + "/items/" + firstItem(cart) + "?cartVersion=" + (before + 1)).andExpect(status().isOk())
                .andExpect(jsonPath("$.items", empty()))
                .andExpect(jsonPath("$.missingForCalculation[?(@ == 'ITEMS')]").exists());
    }

    @Test
    void aStaleVersionOfTheNeedStopsEveryChangeOfItems() throws Exception {
        UUID cart = createCart(Map.of());
        long stale = version(cart);
        addItem(cart, catalogItem(milk, "20", "L")).andExpect(status().isCreated());
        UUID item = firstItem(cart);

        owner.client().post(cartUrl(cart) + "/items", withFields(catalogItem(coffee, "1", "KG"), m("cartVersion", stale)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));
        owner.client().patch(cartUrl(cart) + "/items/" + item, m("note", "Поздно", "cartVersion", stale))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONCURRENT_MODIFICATION"));
        owner.client().get(cartUrl(cart)).andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].note").value(nullValue()));
    }

    @Test
    void aHiddenOrMissingProductIsNotFound() throws Exception {
        UUID stranger = insertSupplier(false);
        UUID hidden = insertProduct("Скрытый " + UUID.randomUUID(), null, "L", "UNREVIEWED", stranger);
        UUID visibleOfPublished = insertProduct("Скрытый, профиль опубликован " + UUID.randomUUID(), null, "L", "UNREVIEWED", publishedSupplier);
        UUID cart = createCart(Map.of());

        addItem(cart, catalogItem(hidden, "1", "L")).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        addItem(cart, catalogItem(UUID.randomUUID(), "1", "L")).andExpect(status().isNotFound());
        // D-32: an unreviewed product is hidden even when the profile of its creator is published
        addItem(cart, catalogItem(visibleOfPublished, "1", "L")).andExpect(status().isNotFound());

        addItem(cart, m("kind", "CUSTOM", "name", "Свободная", "quantity", m("value", "1", "unit", "L"))).andExpect(status().isCreated());
        UUID custom = UUID.fromString(((List<String>) JsonPath.read(body(owner.client().get(cartUrl(cart))), "$.items[?(@.kind=='CUSTOM')].id")).getFirst());
        patchItem(cart, custom, m("kind", "CATALOG", "productId", hidden)).andExpect(status().isNotFound());
        patchItem(cart, custom, m("kind", "CATALOG", "productId", UUID.randomUUID())).andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------------------------------------------ status

    @Test
    void anyChangeOfACalculatedNeedMakesItRequireRecalculation() throws Exception {
        UUID second = createBranch(owner, org, "Второй");
        UUID cart = createCart(Map.of("branchId", branch));
        addItem(cart, catalogItem(milk, "20", "L")).andExpect(status().isCreated());
        UUID item = firstItem(cart);

        calculated(cart);
        owner.client().patch(cartUrl(cart), Map.of("title", "Просто название", "version", version(cart))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CALCULATED"));

        patchItem(cart, item, m("allowAnalogs", true)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RECALCULATION_REQUIRED"));
        calculated(cart);
        addItem(cart, catalogItem(coffee, "1", "KG")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("RECALCULATION_REQUIRED"));
        calculated(cart);
        owner.client().delete(cartUrl(cart) + "/items/" + item + "?cartVersion=" + version(cart)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RECALCULATION_REQUIRED"));
        calculated(cart);
        owner.client().patch(cartUrl(cart), Map.of("branchId", second, "version", version(cart))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RECALCULATION_REQUIRED"));
        calculated(cart);
        constraints(cart, "2099-01-01", "ANY", List.of(), List.of(), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RECALCULATION_REQUIRED"));
    }

    @Test
    void aCheckedOutNeedCanBeReadButNotChanged() throws Exception {
        UUID cart = createCart(Map.of("branchId", branch));
        addItem(cart, catalogItem(milk, "20", "L")).andExpect(status().isCreated());
        UUID item = firstItem(cart);
        long current = version(cart);
        jdbc.update("update cart set status = 'CHECKED_OUT' where id = ?", cart);

        owner.client().get(cartUrl(cart)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CHECKED_OUT"));
        owner.client().patch(cartUrl(cart), Map.of("title", "Новое", "version", current)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CART_CHECKED_OUT"));
        constraints(cart, null, "ANY", List.of(), List.of(), null).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CART_CHECKED_OUT"));
        addItem(cart, catalogItem(coffee, "1", "KG")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CART_CHECKED_OUT"));
        patchItem(cart, item, m("allowAnalogs", true)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CART_CHECKED_OUT"));
        owner.client().delete(cartUrl(cart) + "/items/" + item + "?cartVersion=" + current).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CART_CHECKED_OUT"));
        owner.client().delete(cartUrl(cart)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CART_CHECKED_OUT"));
        owner.client().get(cartUrl(cart)).andExpect(jsonPath("$.items", hasSize(1)));
    }

    // ------------------------------------------------------------------------------------------------ the list

    @Test
    void theListFiltersByStatusAndBranchAndSortsByDate() throws Exception {
        UUID second = createBranch(owner, org, "Второй");
        UUID older = createCart(Map.of("branchId", branch, "title", "Первая"));
        UUID middle = createCart(Map.of("branchId", second, "title", "Вторая"));
        UUID newest = createCart(Map.of("title", "Третья"));
        addItem(older, catalogItem(milk, "20", "L")).andExpect(status().isCreated());
        addItem(older, catalogItem(coffee, "5", "KG")).andExpect(status().isCreated());
        jdbc.update("update cart set status = 'CALCULATED' where id = ?", middle);
        jdbc.update("update cart set status = 'CHECKED_OUT' where id = ?", newest);

        // the default: the last change first (the first need was changed last: its items were added after the others were made)
        owner.client().get(carts(org)).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.items[0].id").value(older.toString()))
                .andExpect(jsonPath("$.items[0].itemsCount").value(2))
                .andExpect(jsonPath("$.items[0].version").isNumber())
                .andExpect(jsonPath("$.items[0].openItemsCount").value(0))
                .andExpect(jsonPath("$.items[0].branch.name").value("Филиал"))
                .andExpect(jsonPath("$.items[0].createdBy.displayName").value("User cart-owner"))
                .andExpect(jsonPath("$.items[1].id").value(newest.toString()))
                .andExpect(jsonPath("$.items[1].branch").value(nullValue()))
                .andExpect(jsonPath("$.items[1].itemsCount").value(0));
        owner.client().get(carts(org) + "?sort=createdAt").andExpect(jsonPath("$.items[0].id").value(older.toString()))
                .andExpect(jsonPath("$.items[2].id").value(newest.toString()));
        owner.client().get(carts(org) + "?sort=createdAt,desc").andExpect(jsonPath("$.items[0].id").value(newest.toString()));
        owner.client().get(carts(org) + "?status=DRAFT").andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].id").value(older.toString()));
        owner.client().get(carts(org) + "?status=DRAFT&status=CALCULATED&sort=createdAt").andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[1].id").value(middle.toString()));
        owner.client().get(carts(org) + "?branchId=" + second).andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].id").value(middle.toString()));
        owner.client().get(carts(org) + "?size=2&page=1&sort=createdAt").andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.totalPages").value(2));
        owner.client().get(carts(org) + "?sort=title").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_SORT"));
        owner.client().get(carts(org) + "?status=NOPE").andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------------------------------------------ isolation

    @Test
    void anotherCafeSeesNothingOfMyNeeds() throws Exception {
        UUID cart = createCart(Map.of("branchId", branch, "title", "Секрет " + UUID.randomUUID()));
        addItem(cart, catalogItem(milk, "20", "L")).andExpect(status().isCreated());
        UUID item = firstItem(cart);
        long current = version(cart);

        TestUser other = registerAndLogin("cart-other");
        UUID otherOrg = createOrganization(other, "Other cafe", "CAFE");
        UUID otherBranch = createBranch(other, otherOrg, "Чужой филиал");

        // my organization: not a member
        other.client().get(carts(org)).andExpect(status().isNotFound());
        other.client().post(carts(org), Map.of()).andExpect(status().isNotFound());
        other.client().get(cartUrl(cart)).andExpect(status().isNotFound());
        other.client().patch(cartUrl(cart), Map.of("title", "Взлом", "version", current)).andExpect(status().isNotFound());
        other.client().delete(cartUrl(cart)).andExpect(status().isNotFound());

        // my need through the other café's own path
        String foreign = "/api/organizations/" + otherOrg + "/carts/" + cart;
        other.client().get(foreign).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        other.client().patch(foreign, Map.of("title", "Взлом", "version", current)).andExpect(status().isNotFound());
        other.client().send(HttpMethod.PUT, foreign + "/constraints", Map.of("supplierMode", "ANY", "version", current))
                .andExpect(status().isNotFound());
        other.client().post(foreign + "/items", withFields(catalogItem(coffee, "1", "KG"), m("cartVersion", current)))
                .andExpect(status().isNotFound());
        other.client().patch(foreign + "/items/" + item, m("note", "Взлом", "cartVersion", current)).andExpect(status().isNotFound());
        other.client().delete(foreign + "/items/" + item + "?cartVersion=" + current).andExpect(status().isNotFound());
        other.client().delete(foreign).andExpect(status().isNotFound());

        // a foreign need and a missing one are told apart by nothing
        String foreignAnswer = body(other.client().get(foreign));
        String missingAnswer = body(other.client().get("/api/organizations/" + otherOrg + "/carts/" + UUID.randomUUID()));
        assertThat((String) JsonPath.read(foreignAnswer, "$.detail"))
                .isEqualTo(JsonPath.read(missingAnswer, "$.detail"));
        assertThat(foreignAnswer).doesNotContain("Секрет");

        // the other café's own list holds nothing of mine
        other.client().get(carts(otherOrg)).andExpect(status().isOk()).andExpect(jsonPath("$.items", empty()));
        // and a branch of another café cannot be chosen
        owner.client().post(carts(org), Map.of("branchId", otherBranch)).andExpect(status().isNotFound());
        owner.client().patch(cartUrl(cart), Map.of("branchId", otherBranch, "version", current)).andExpect(status().isNotFound());

        // nothing of mine has changed
        owner.client().get(cartUrl(cart)).andExpect(jsonPath("$.version").value(current))
                .andExpect(jsonPath("$.items", hasSize(1))).andExpect(jsonPath("$.branch.id").value(branch.toString()));
    }

    @Test
    void anItemIsFoundOnlyThroughTheNeedItBelongsTo() throws Exception {
        UUID first = createCart(Map.of());
        UUID second = createCart(Map.of());
        addItem(first, catalogItem(milk, "20", "L")).andExpect(status().isCreated());
        addItem(second, catalogItem(coffee, "5", "KG")).andExpect(status().isCreated());
        UUID itemOfFirst = firstItem(first);
        long current = version(second);

        patchItem(second, itemOfFirst, m("note", "Чужая позиция")).andExpect(status().isNotFound());
        owner.client().delete(cartUrl(second) + "/items/" + itemOfFirst + "?cartVersion=" + current).andExpect(status().isNotFound());
        owner.client().get(cartUrl(first)).andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].note").value(nullValue()));
        owner.client().get(cartUrl(second)).andExpect(jsonPath("$.version").value(current));
    }

    @Test
    void aSupplierOrganizationHasNoNeeds() throws Exception {
        TestUser supplierOwner = registerAndLogin("cart-supplier");
        UUID supplierOrg = createOrganization(supplierOwner, "Supplier", "SUPPLIER");

        supplierOwner.client().get(carts(supplierOrg)).andExpect(status().isNotFound());
        supplierOwner.client().post(carts(supplierOrg), Map.of()).andExpect(status().isNotFound());
        supplierOwner.client().get(carts(supplierOrg) + "/" + UUID.randomUUID()).andExpect(status().isNotFound());
        // and the café's need is not theirs
        UUID cart = createCart(Map.of());
        supplierOwner.client().get("/api/organizations/" + supplierOrg + "/carts/" + cart).andExpect(status().isNotFound());
    }

    @Test
    void anAnalystReadsAndTheOwnerEdits() throws Exception {
        UUID cart = createCart(Map.of("branchId", branch));
        addItem(cart, catalogItem(milk, "20", "L")).andExpect(status().isCreated());
        UUID item = firstItem(cart);
        long current = version(cart);
        TestUser analyst = registerAndLogin("cart-analyst");
        owner.client().post("/api/organizations/" + org + "/members", Map.of("email", analyst.email(), "role", "MEMBER"))
                .andExpect(status().isCreated());

        analyst.client().get(carts(org)).andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(1)));
        analyst.client().get(cartUrl(cart)).andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(1)));

        analyst.client().post(carts(org), Map.of()).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        analyst.client().patch(cartUrl(cart), Map.of("title", "Нельзя", "version", current)).andExpect(status().isForbidden());
        analyst.client().send(HttpMethod.PUT, cartUrl(cart) + "/constraints", Map.of("supplierMode", "ANY", "version", current))
                .andExpect(status().isForbidden());
        analyst.client().post(cartUrl(cart) + "/items", withFields(catalogItem(coffee, "1", "KG"), m("cartVersion", current)))
                .andExpect(status().isForbidden());
        analyst.client().patch(cartUrl(cart) + "/items/" + item, m("note", "Нельзя", "cartVersion", current)).andExpect(status().isForbidden());
        analyst.client().delete(cartUrl(cart) + "/items/" + item + "?cartVersion=" + current).andExpect(status().isForbidden());
        analyst.client().delete(cartUrl(cart)).andExpect(status().isForbidden());
        owner.client().get(cartUrl(cart)).andExpect(jsonPath("$.version").value(current)).andExpect(jsonPath("$.title").value(nullValue()));
    }

    @Test
    void withoutASessionEverythingIsRefused() throws Exception {
        UUID cart = createCart(Map.of());
        kz.optibuy.ApiClient anonymous = newClient();

        anonymous.get(carts(org)).andExpect(status().isUnauthorized());
        anonymous.get(cartUrl(cart)).andExpect(status().isUnauthorized());
        anonymous.post(carts(org), Map.of()).andExpect(status().isUnauthorized());
        anonymous.delete(cartUrl(cart)).andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------------------------------------------ helpers

    private static String carts(UUID organization) {
        return "/api/organizations/" + organization + "/carts";
    }

    private String cartUrl(UUID cart) {
        return carts(org) + "/" + cart;
    }

    /** A map in the order given, for request bodies of mixed values. */
    private static Map<String, Object> m(Object... keysAndValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            map.put((String) keysAndValues[i], keysAndValues[i + 1]);
        }
        return map;
    }

    private static Map<String, Object> withFields(Map<String, Object> item, Map<String, Object> more) {
        Map<String, Object> all = new LinkedHashMap<>(item);
        all.putAll(more);
        return all;
    }

    private static Map<String, Object> catalogItem(UUID product, String value, String unit) {
        return m("kind", "CATALOG", "productId", product, "quantity", m("value", value, "unit", unit));
    }

    private UUID createCart(Map<String, Object> body) throws Exception {
        ResultActions created = owner.client().post(carts(org), body);
        created.andExpect(status().isCreated());
        return UUID.fromString(JsonPath.read(body(created), "$.id"));
    }

    private long version(UUID cart) throws Exception {
        Number version = JsonPath.read(body(owner.client().get(cartUrl(cart))), "$.version");
        return version.longValue();
    }

    private UUID firstItem(UUID cart) throws Exception {
        return UUID.fromString(JsonPath.read(body(owner.client().get(cartUrl(cart))), "$.items[0].id"));
    }

    /** Adds the item with the current version of the need, as a client that has just read it does. */
    private ResultActions addItem(UUID cart, Map<String, Object> item) throws Exception {
        return owner.client().post(cartUrl(cart) + "/items", withFields(item, m("cartVersion", version(cart))));
    }

    private ResultActions patchItem(UUID cart, UUID item, Map<String, Object> changes) throws Exception {
        return owner.client().patch(cartUrl(cart) + "/items/" + item, withFields(changes, m("cartVersion", version(cart))));
    }

    private ResultActions constraints(UUID cart, String date, String mode, List<UUID> selected, List<UUID> excluded,
            Integer maxSuppliers) throws Exception {
        Map<String, Object> body = m("supplierMode", mode, "selectedSupplierIds", selected, "excludedSupplierIds", excluded,
                "version", version(cart));
        if (date != null) {
            body.put("desiredDeliveryDate", date);
        }
        if (maxSuppliers != null) {
            body.put("maxSuppliers", maxSuppliers);
        }
        return owner.client().send(HttpMethod.PUT, cartUrl(cart) + "/constraints", body);
    }

    /** The calculation does not exist yet (M-08): the status is set the way it will be set, to test what changes it. */
    private void calculated(UUID cart) {
        jdbc.update("update cart set status = 'CALCULATED' where id = ?", cart);
    }

    private UUID createBranchInZone(TestUser user, UUID organization, String name, UUID deliveryZone) throws Exception {
        ResultActions created = user.client().post("/api/organizations/" + organization + "/branches",
                Map.of("name", name, "address", Map.of("city", "ALMATY", "street", "ул. Абая", "building", "10"),
                        "deliveryZoneId", deliveryZone));
        created.andExpect(status().isCreated());
        return UUID.fromString(JsonPath.read(body(created), "$.id"));
    }

    private UUID insertSupplier(boolean published) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into supplier (id, name, published_at, source_kind, created_at, updated_at, version) "
                + "values (?, ?, " + (published ? "now()" : "null") + ", 'OPERATOR', now(), now(), 0)", id, "Поставщик " + id);
        return id;
    }

    private UUID insertProduct(String nameRu, String nameKk, String baseUnit, String reviewStatus, UUID creator) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into product (id, category_id, name_ru, name_kk, base_unit, review_status, created_by_supplier_id, "
                + "created_at, updated_at, version) values (?, ?, ?, ?, ?, ?, ?, now(), now(), 0)",
                id, category, nameRu, nameKk, baseUnit, reviewStatus, creator);
        return id;
    }
}
