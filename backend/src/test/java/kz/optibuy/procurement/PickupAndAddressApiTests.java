package kz.optibuy.procurement;

import static org.assertj.core.api.Assertions.assertThat;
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

/**
 * D-38 pickup and D-39 the address of the delivery chosen at the checkout: the supplier says it allows pickup, the café marks the
 * group of the supplier, the delivery of that group is a known zero, the text of the request and the sub-order say how the order is
 * handed over.
 */
class PickupAndAddressApiTests extends CartTestSupport {

    private UUID dairy;
    private UUID mill;
    private UUID milkAtDairy;
    private UUID flourAtMill;

    @BeforeEach
    void suppliers() {
        dairy = supplier("Алатау");
        mill = supplier("Мельница");
        terms(dairy, "FIXED", "1500", "NONE", null);
        terms(mill, "FIXED", "1000", "NONE", null);
        jdbc.update("update delivery_terms set pickup_available = true, pickup_note_ru = 'с 9 до 18', pickup_note_kk = '9-дан 18-ге' "
                + "where supplier_id = ?", dairy);
        jdbc.update("update supplier set address_city = 'ALMATY', address_street = 'Розыбакиева', address_building = '5' where id = ?", dairy);
        milkAtDairy = bottle(dairy, product("Молоко"), "500");
        flourAtMill = bottle(mill, product("Мука"), "700");
    }

    private void fill() throws Exception {
        put(milkAtDairy, "4").andExpect(status().isOk());
        put(flourAtMill, "2").andExpect(status().isOk());
    }

    private String pickupUrl(UUID organization, UUID branchId, UUID supplier) {
        return "/api/organizations/" + organization + "/cart/suppliers/" + supplier + "/pickup?branchId=" + branchId;
    }

    private ResultActions setPickup(UUID supplier, boolean pickup) throws Exception {
        return owner.client().send(HttpMethod.PUT, pickupUrl(org, branch, supplier), Map.of("pickup", pickup));
    }

    private static Map<String, Object> address(String street, String building) {
        Map<String, Object> address = new LinkedHashMap<>();
        address.put("city", "ALMATY");
        address.put("street", street);
        address.put("building", building);
        return address;
    }

    private ResultActions checkoutWithAddresses(String plan, String fingerprint, Object common, Object perSupplier) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("plan", plan);
        body.put("fingerprint", fingerprint);
        body.put("desiredDeliveryDate", FAR);
        if (common != null) {
            body.put("deliveryAddress", common);
        }
        if (perSupplier != null) {
            body.put("supplierDeliveryAddresses", perSupplier);
        }
        return owner.client().withHeader("Idempotency-Key", UUID.randomUUID().toString())
                .post("/api/organizations/" + org + "/cart/checkout?branchId=" + branch, body);
    }

    private static String sub(String purchase, UUID supplier, String field) {
        return JsonPath.<List<Object>>read(purchase, "$.subOrders[?(@.supplier.id=='" + supplier + "')]." + field).getFirst().toString();
    }

    // ------------------------------------------------------------------------------------------------ the cart flag

    @Test
    void theFlagMakesTheDeliveryOfTheGroupAKnownZeroAndCanBeCleared() throws Exception {
        fill();
        getCart().andExpect(jsonPath("$.groups[?(@.supplier.id=='" + dairy + "')].pickupAvailable").value(true))
                .andExpect(jsonPath("$.groups[?(@.supplier.id=='" + dairy + "')].pickup").value(false))
                .andExpect(jsonPath("$.groups[?(@.supplier.id=='" + mill + "')].pickupAvailable").value(false))
                .andExpect(jsonPath("$.totals.total.amount").value("5900.00"));

        setPickup(dairy, true).andExpect(status().isOk())
                .andExpect(jsonPath("$.groups[?(@.supplier.id=='" + dairy + "')].pickup").value(true))
                .andExpect(jsonPath("$.groups[?(@.supplier.id=='" + dairy + "')].delivery.kind").value("PICKUP"))
                .andExpect(jsonPath("$.groups[?(@.supplier.id=='" + dairy + "')].total.amount").value("2000.00"))
                .andExpect(jsonPath("$.totals.deliveryKnown.amount").value("1000.00"))
                .andExpect(jsonPath("$.totals.total.amount").value("4400.00"));

        setPickup(dairy, false).andExpect(status().isOk())
                .andExpect(jsonPath("$.groups[?(@.supplier.id=='" + dairy + "')].pickup").value(false))
                .andExpect(jsonPath("$.groups[?(@.supplier.id=='" + dairy + "')].delivery.kind").value("KNOWN"))
                .andExpect(jsonPath("$.totals.total.amount").value("5900.00"));
    }

    @Test
    void pickupAtASupplierThatDoesNotAllowItIsAConflictAndAnUnknownSupplierIsNotFound() throws Exception {
        fill();
        setPickup(mill, true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PICKUP_NOT_AVAILABLE"));
        setPickup(mill, false).andExpect(status().isOk());
        setPickup(supplier("Чужой"), true).andExpect(status().isNotFound());
        setPickup(UUID.randomUUID(), false).andExpect(status().isNotFound());
    }

    @Test
    void aSupplierThatTurnsPickupOffLosesTheFlagAndGetsItBackWhenItReturns() throws Exception {
        fill();
        setPickup(dairy, true).andExpect(status().isOk());
        jdbc.update("update delivery_terms set pickup_available = false where supplier_id = ?", dairy);

        getCart().andExpect(jsonPath("$.groups[?(@.supplier.id=='" + dairy + "')].pickupAvailable").value(false))
                .andExpect(jsonPath("$.groups[?(@.supplier.id=='" + dairy + "')].pickup").value(false))
                .andExpect(jsonPath("$.groups[?(@.supplier.id=='" + dairy + "')].delivery.kind").value("KNOWN"));

        jdbc.update("update delivery_terms set pickup_available = true where supplier_id = ?", dairy);
        getCart().andExpect(jsonPath("$.groups[?(@.supplier.id=='" + dairy + "')].pickup").value(true));
    }

    @Test
    void theFlagGoesWhenTheLastLineOfTheSupplierGoesAndWhenTheCartIsCleared() throws Exception {
        fill();
        setPickup(dairy, true).andExpect(status().isOk());
        owner.client().delete(lineUrl(org, branch, milkAtDairy)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select count(*) from cart_supplier_pickup where cart_id in (select id from cart where branch_id = ?)", Long.class, branch)).isZero();

        put(milkAtDairy, "1").andExpect(status().isOk())
                .andExpect(jsonPath("$.groups[?(@.supplier.id=='" + dairy + "')].pickup").value(false));
        setPickup(dairy, true).andExpect(status().isOk());
        owner.client().delete("/api/organizations/" + org + "/cart?branchId=" + branch).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select count(*) from cart_supplier_pickup where cart_id in (select id from cart where branch_id = ?)", Long.class, branch)).isZero();
    }

    @Test
    void pickupDoesNotRemoveTheMinimumOrder() throws Exception {
        jdbc.update("update delivery_terms set min_order_kind = 'AMOUNT', min_order_amount = 10000, min_order_currency = 'KZT', "
                + "min_order_includes_delivery = 'NO' where supplier_id = ?", dairy);
        put(milkAtDairy, "2").andExpect(status().isOk());

        setPickup(dairy, true).andExpect(status().isOk())
                .andExpect(jsonPath("$.groups[0].minimumOrder.met").value("NO"))
                .andExpect(jsonPath("$.groups[0].minimumOrder.shortfall.amount").value("9000.00"));
    }

    @Test
    void oneCafeCannotSetTheFlagInTheCartOfAnother() throws Exception {
        fill();
        TestUser other = registerAndLogin("pickup-intruder");
        UUID otherOrg = createOrganization(other, "Other", "CAFE");
        UUID otherBranch = branchIn(other, otherOrg, "Чужой", zone);

        other.client().send(HttpMethod.PUT, pickupUrl(otherOrg, branch, dairy), Map.of("pickup", true)).andExpect(status().isNotFound());
        other.client().send(HttpMethod.PUT, pickupUrl(org, branch, dairy), Map.of("pickup", true)).andExpect(status().isNotFound());
        // its own branch has no cart with this supplier
        other.client().send(HttpMethod.PUT, pickupUrl(otherOrg, otherBranch, dairy), Map.of("pickup", true)).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("select count(*) from cart_supplier_pickup where cart_id in (select id from cart where branch_id = ?)", Long.class, branch)).isZero();
    }

    @Test
    void anArchivedBranchRefusesTheFlag() throws Exception {
        fill();
        jdbc.update("update branch set is_default = false, archived = true where id = ?", branch);

        setPickup(dairy, true).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BRANCH_ARCHIVED"));
    }

    // ------------------------------------------------------------------------------------------------ the optimizer

    @Test
    void aSupplierThatPicksUpIsNotExcludedByTheZoneOrTheDateAndItsDeliveryIsZero() throws Exception {
        // the dairy serves another zone only and needs a very long time: without pickup it is out of the plan
        jdbc.update("update delivery_zone_terms set zone_id = ?, lead_time_days = 365 where supplier_id = ?",
                insertDeliveryZone("Другая " + UUID.randomUUID(), null, false), dairy);
        put(milkAtDairy, "4").andExpect(status().isOk());

        previewWith(false, false, tomorrow()).andExpect(status().isOk())
                .andExpect(jsonPath("$.plans[1].kind").value("CHEAPEST"))
                .andExpect(jsonPath("$.plans[1].feasible").value(false));
        String before = fingerprintWith(tomorrow());

        // as in the cart the zone is unknown; with pickup it is a zero
        setPickup(dairy, true).andExpect(status().isOk());
        String after = fingerprintWith(tomorrow());
        assertThat(after).isNotEqualTo(before);
        previewWith(false, false, tomorrow()).andExpect(status().isOk())
                .andExpect(jsonPath("$.plans[1].feasible").value(true))
                .andExpect(jsonPath("$.plans[1].parts[0].delivery.kind").value("PICKUP"))
                .andExpect(jsonPath("$.plans[1].totals.deliveryKnown.amount").value("0.00"))
                .andExpect(jsonPath("$.plans[1].totals.total.amount").value("2000.00"))
                .andExpect(jsonPath("$.plans[1].confirmed").value(true));
    }

    private static String tomorrow() {
        return java.time.LocalDate.now().plusDays(2).toString();
    }

    private String fingerprintWith(String date) throws Exception {
        return JsonPath.read(body(previewWith(false, false, date).andExpect(status().isOk())), "$.fingerprint");
    }

    @Test
    void aLineMovedToAnotherSupplierTravelsWithThatSuppliersDelivery() throws Exception {
        // the mill sells the same milk; the plan with fewer deliveries moves the milk there and the mill delivers
        UUID milk = product("Общее молоко");
        UUID cartMilk = bottle(dairy, milk, "500");
        bottle(mill, milk, "520");
        put(cartMilk, "4").andExpect(status().isOk());
        put(flourAtMill, "2").andExpect(status().isOk());
        setPickup(dairy, true).andExpect(status().isOk());

        previewWith(false, false, tomorrow()).andExpect(status().isOk())
                .andExpect(jsonPath("$.plans[0].parts[?(@.supplier.id=='" + dairy + "')].delivery.kind").value("PICKUP"))
                .andExpect(jsonPath("$.plans[2].kind").value("FEWER_DELIVERIES"))
                .andExpect(jsonPath("$.plans[2].parts[0].supplier.id").value(mill.toString()))
                .andExpect(jsonPath("$.plans[2].parts[0].delivery.kind").value("KNOWN"));
    }

    // ------------------------------------------------------------------------------------------------ checkout

    @Test
    void pickupIsKeptInTheSubOrderAndTheTextSaysSo() throws Exception {
        fill();
        setPickup(dairy, true).andExpect(status().isOk());
        String purchase = body(checkout("AS_IS", fingerprint(), FAR, UUID.randomUUID().toString()).andExpect(status().isCreated())
                .andExpect(jsonPath("$.subOrders", hasSize(2))));

        assertThat(sub(purchase, dairy, "fulfillment")).isEqualTo("PICKUP");
        assertThat(sub(purchase, dairy, "pickupAddress")).isEqualTo("Алматы, Розыбакиева, 5");
        assertThat(sub(purchase, dairy, "delivery.kind")).isEqualTo("PICKUP");
        assertThat(JsonPath.<List<Object>>read(purchase, "$.subOrders[?(@.supplier.id=='" + dairy + "')].deliveryAddress").getFirst())
                .isNull();
        assertThat(sub(purchase, dairy, "deliveryAddressChanged")).isEqualTo("false");
        String text = sub(purchase, dairy, "requestText");
        assertThat(text).contains("Самовывоз: заберём сами.").contains("Адрес: Алматы, Розыбакиева, 5.").doesNotContain("Нужна доставка")
                .doesNotContain("ул. Абая").doesNotContain("другому адресу");

        assertThat(sub(purchase, mill, "fulfillment")).isEqualTo("DELIVERY");
        assertThat(sub(purchase, mill, "requestText")).contains("Нужна доставка: Алматы, ул. Абая, 10.").doesNotContain("Самовывоз");
        // the flags are cleared with the cart
        assertThat(jdbc.queryForObject("select count(*) from cart_supplier_pickup where cart_id in (select id from cart where branch_id = ?)", Long.class, branch)).isZero();
    }

    @Test
    void pickupTextInKazakhAndWithoutAnAddressOfTheSupplier() throws Exception {
        jdbc.update("update supplier set address_city = null, address_street = null, address_building = null where id = ?", dairy);
        put(milkAtDairy, "1").andExpect(status().isOk());
        setPickup(dairy, true).andExpect(status().isOk());
        String fingerprint = JsonPath.read(body(owner.client().withHeader("Accept-Language", "kk")
                .post("/api/organizations/" + org + "/cart/checkout-preview?branchId=" + branch, null)), "$.fingerprint");

        String purchase = body(owner.client().withHeader("Accept-Language", "kk").withHeader("Idempotency-Key", UUID.randomUUID().toString())
                .post("/api/organizations/" + org + "/cart/checkout?branchId=" + branch,
                        Map.of("plan", "AS_IS", "fingerprint", fingerprint, "desiredDeliveryDate", FAR)).andExpect(status().isCreated()));
        owner.client().withoutHeader("Accept-Language");

        assertThat(JsonPath.<Object>read(purchase, "$.subOrders[0].pickupAddress")).isNull();
        assertThat((String) JsonPath.read(purchase, "$.subOrders[0].requestText")).contains("Өзін-өзі алып кету")
                .doesNotContain("Мекенжай:");
    }

    @Test
    void theCommonAddressIsUsedForEverySupplierAndASupplierAddressWinsOverIt() throws Exception {
        fill();
        String fingerprint = fingerprint();
        String purchase = body(checkoutWithAddresses("AS_IS", fingerprint, address("Достык", "7"),
                List.of(Map.of("supplierId", mill, "address", address("Сатпаева", "9")))).andExpect(status().isCreated()));

        assertThat(sub(purchase, dairy, "deliveryAddress.street")).isEqualTo("Достык");
        assertThat(sub(purchase, dairy, "deliveryAddressChanged")).isEqualTo("true");
        assertThat(sub(purchase, dairy, "requestText")).contains("Нужна доставка: Алматы, Достык, 7.")
                .contains("Доставка по другому адресу — подтвердите стоимость и срок.").doesNotContain("Сатпаева");
        assertThat(sub(purchase, mill, "deliveryAddress.street")).isEqualTo("Сатпаева");
        assertThat(sub(purchase, mill, "requestText")).contains("Нужна доставка: Алматы, Сатпаева, 9.").doesNotContain("Достык");
        assertThat(sub(purchase, mill, "fulfillment")).isEqualTo("DELIVERY");
    }

    @Test
    void theAddressOfTheBranchAgainIsNotAChangeAndNoAddressMeansTheBranch() throws Exception {
        fill();
        String purchase = body(checkoutWithAddresses("AS_IS", fingerprint(), address(" ул. абая ", "10"), null)
                .andExpect(status().isCreated()));

        assertThat(sub(purchase, dairy, "deliveryAddressChanged")).isEqualTo("false");
        assertThat(sub(purchase, dairy, "requestText")).doesNotContain("другому адресу");

        put(milkAtDairy, "1").andExpect(status().isOk());
        String plain = body(checkoutAsIs().andExpect(status().isCreated()));
        assertThat(sub(plain, dairy, "deliveryAddress.street")).isEqualTo("ул. Абая");
        assertThat(sub(plain, dairy, "deliveryAddressChanged")).isEqualTo("false");
    }

    @Test
    void anAddressForAPickupSupplierIsNotApplied() throws Exception {
        fill();
        setPickup(dairy, true).andExpect(status().isOk());
        String purchase = body(checkoutWithAddresses("AS_IS", fingerprint(), address("Достык", "7"),
                List.of(Map.of("supplierId", dairy, "address", address("Сатпаева", "9")))).andExpect(status().isCreated()));

        assertThat(JsonPath.<List<Object>>read(purchase, "$.subOrders[?(@.supplier.id=='" + dairy + "')].deliveryAddress").getFirst())
                .isNull();
        assertThat(sub(purchase, dairy, "requestText")).doesNotContain("Достык").doesNotContain("Сатпаева");
        assertThat(sub(purchase, mill, "deliveryAddress.street")).isEqualTo("Достык");
    }

    @Test
    void badAddressesAreRefusedWithThePathOfTheField() throws Exception {
        fill();
        String fingerprint = fingerprint();

        checkoutWithAddresses("AS_IS", fingerprint, address("", "7"), null).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("deliveryAddress.street"));
        checkoutWithAddresses("AS_IS", fingerprint, null,
                List.of(Map.of("supplierId", dairy, "address", address("Достык", " ")))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("supplierDeliveryAddresses[0].address.building"));
        Map<String, Object> halfPoint = address("Достык", "7");
        halfPoint.put("location", Map.of("lat", 43.2, "lng", 500));
        checkoutWithAddresses("AS_IS", fingerprint, halfPoint, null).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("deliveryAddress.location"));
        // a supplier that is not in the plan
        checkoutWithAddresses("AS_IS", fingerprint, null,
                List.of(Map.of("supplierId", UUID.randomUUID(), "address", address("Достык", "7")))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("supplierDeliveryAddresses[0].supplierId"));
        assertThat(jdbc.queryForObject("select count(*) from purchase where branch_id = ?", Long.class, branch)).isZero();
    }

    @Test
    void aSubOrderFromBeforeD39ReadsAsDeliveryToTheBranchAddress() throws Exception {
        fill();
        String purchase = body(checkoutAsIs().andExpect(status().isCreated()));
        UUID purchaseId = UUID.fromString(JsonPath.read(purchase, "$.id"));
        // what a row made before V016 looks like: the columns hold their defaults
        jdbc.update("update sub_order set delivery_address = null, fulfillment = 'DELIVERY', delivery_address_changed = false "
                + "where purchase_id = ?", purchaseId);

        String read = body(owner.client().get("/api/organizations/" + org + "/purchases/" + purchaseId).andExpect(status().isOk())
                .andExpect(jsonPath("$.subOrders[0].deliveryAddress.street").value("ул. Абая"))
                .andExpect(jsonPath("$.subOrders[0].fulfillment").value("DELIVERY"))
                .andExpect(jsonPath("$.subOrders[0].pickupAddress").value(nullValue()))
                .andExpect(jsonPath("$.subOrders[0].deliveryAddressChanged").value(false)));
        assertThat(read).contains("deliveryAddress");
        assertThat(jdbc.queryForObject("select count(*) from sub_order where purchase_id = ? and delivery_address is null", Long.class,
                purchaseId)).as("history is not rewritten").isEqualTo(2L);
    }

    // ------------------------------------------------------------------------------------------------ the supplier side and the catalog

    @Test
    void theSupplierSetsPickupAndTheCatalogShowsIt() throws Exception {
        TestUser supplierOwner = registerAndLogin("pickup-supplier");
        UUID supplierOrg = createOrganization(supplierOwner, "Поставщик " + UUID.randomUUID(), "SUPPLIER");
        String url = "/api/organizations/" + supplierOrg + "/supplier/delivery-terms";

        supplierOwner.client().get(url).andExpect(status().isOk()).andExpect(jsonPath("$.pickup.available").value(false))
                .andExpect(jsonPath("$.pickup.note").value(nullValue()));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("zones", List.of());
        body.put("minimumOrder", Map.of("kind", "NONE"));
        body.put("pickup", Map.of("available", true, "note", Map.of("ru", "Звоните за час", "kk", "Бір сағат бұрын қоңырау шалыңыз")));
        body.put("version", 0);
        supplierOwner.client().send(HttpMethod.PUT, url, body).andExpect(status().isOk())
                .andExpect(jsonPath("$.pickup.available").value(true)).andExpect(jsonPath("$.pickup.note.ru").value("Звоните за час"));

        // pickup absent: unchanged
        Map<String, Object> again = new LinkedHashMap<>(body);
        again.remove("pickup");
        again.put("version", 1);
        supplierOwner.client().send(HttpMethod.PUT, url, again).andExpect(status().isOk())
                .andExpect(jsonPath("$.pickup.available").value(true)).andExpect(jsonPath("$.pickup.note.kk").value("Бір сағат бұрын қоңырау шалыңыз"));
        // explicitly off, without a note
        again.put("pickup", Map.of("available", false));
        again.put("version", 2);
        supplierOwner.client().send(HttpMethod.PUT, url, again).andExpect(status().isOk())
                .andExpect(jsonPath("$.pickup.available").value(false)).andExpect(jsonPath("$.pickup.note").value(nullValue()));
        // too long a note
        again.put("pickup", Map.of("available", true, "note", Map.of("ru", "я".repeat(501))));
        again.put("version", 3);
        supplierOwner.client().send(HttpMethod.PUT, url, again).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("pickup.note.ru"));
    }

    @Test
    void theCatalogShowsPickupOfTheOfferAndInTheTermsOfTheSupplier() throws Exception {
        UUID product = product("Йогурт");
        UUID withPickup = bottle(dairy, product, "300");
        UUID without = bottle(mill, product, "310");

        owner.client().get("/api/organizations/" + org + "/catalog/offers/" + withPickup + "?branchId=" + branch).andExpect(status().isOk())
                .andExpect(jsonPath("$.pickupAvailable").value(true));
        owner.client().get("/api/organizations/" + org + "/catalog/offers/" + without).andExpect(status().isOk())
                .andExpect(jsonPath("$.pickupAvailable").value(false));
        String list = body(owner.client().get("/api/organizations/" + org + "/catalog/products/" + product + "/offers?branchId=" + branch)
                .andExpect(status().isOk()));
        assertThat(JsonPath.<List<Boolean>>read(list, "$.items[?(@.id=='" + withPickup + "')].pickupAvailable")).containsExactly(true);
        assertThat(JsonPath.<List<Boolean>>read(list, "$.items[?(@.id=='" + without + "')].pickupAvailable")).containsExactly(false);

        owner.client().get("/api/organizations/" + org + "/catalog/suppliers/" + dairy).andExpect(status().isOk())
                .andExpect(jsonPath("$.deliveryTerms.pickup.available").value(true))
                .andExpect(jsonPath("$.deliveryTerms.pickup.note").value("с 9 до 18"));
        owner.client().withHeader("Accept-Language", "kk").get("/api/organizations/" + org + "/catalog/suppliers/" + dairy)
                .andExpect(jsonPath("$.deliveryTerms.pickup.note").value("9-дан 18-ге"));
        owner.client().withoutHeader("Accept-Language");
        owner.client().get("/api/organizations/" + org + "/catalog/suppliers/" + mill).andExpect(status().isOk())
                .andExpect(jsonPath("$.deliveryTerms.pickup.available").value(false))
                .andExpect(jsonPath("$.deliveryTerms.pickup.note").value(nullValue()));
    }
}
