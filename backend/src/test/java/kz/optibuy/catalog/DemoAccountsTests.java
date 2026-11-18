package kz.optibuy.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import com.jayway.jsonpath.JsonPath;

import kz.optibuy.ApiClient;
import kz.optibuy.IntegrationTestSupport;
import kz.optibuy.catalog.demo.DemoAccounts;
import kz.optibuy.catalog.demo.DemoDataLoader;

/**
 * Q-03: the accounts of the hosted stand, made from {@code DEMO_ACCOUNTS_PASSWORD}. They need the base of
 * {@link DemoDataLoader}, so this class runs in the profile {@code demo}, where both runners have already run once at start-up.
 * The database is shared with the other tests, so everything is removed when the class is done, and every test starts from
 * a database without the accounts.
 */
@ActiveProfiles("demo")
@TestPropertySource(properties = "optibuy.demo.accounts.password=" + DemoAccountsTests.HOSTED_PASSWORD)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DemoAccountsTests extends IntegrationTestSupport {

    static final String HOSTED_PASSWORD = "hosted stand password 1";
    private static final String[] EMAILS = {DemoAccounts.CAFE_EMAIL, DemoAccounts.SUPPLIER_EMAIL, DemoAccounts.OPERATOR_EMAIL};

    @Autowired
    DemoAccounts accounts;

    @BeforeEach
    void startWithoutTheAccounts() {
        removeTheAccounts();
    }

    @AfterAll
    void removeEverything() {
        removeTheAccounts();
        // the base of the loader, as DemoDataLoaderTests removes it
        jdbc.update("delete from cart_item where product_id in (select id from product where is_demo)");
        jdbc.update("delete from offer where supplier_id in (select id from supplier where is_demo)");
        jdbc.update("delete from price_import_row where price_import_id in (select id from price_import where supplier_id in "
                + "(select id from supplier where is_demo))");
        jdbc.update("delete from price_import where supplier_id in (select id from supplier where is_demo)");
        jdbc.update("delete from delivery_zone_terms where supplier_id in (select id from supplier where is_demo)");
        jdbc.update("delete from delivery_terms where supplier_id in (select id from supplier where is_demo)");
        jdbc.update("delete from supplier_category where supplier_id in (select id from supplier where is_demo)");
        jdbc.update("delete from supplier where is_demo");
        jdbc.update("delete from product where is_demo");
        jdbc.update("delete from category where slug like 'demo-%'");
        jdbc.update("delete from delivery_zone where name_ru like '%район' and city = 'ALMATY' "
                + "and not exists (select 1 from branch where delivery_zone_id = delivery_zone.id) and name_ru in "
                + "('Алатауский район', 'Алмалинский район', 'Ауэзовский район', 'Бостандыкский район', 'Жетысуский район', "
                + "'Медеуский район', 'Наурызбайский район', 'Турксибский район')");
        jdbc.update("delete from staff_member where user_id in (select id from user_account where email = ?)",
                DemoDataLoader.OPERATOR_EMAIL);
        jdbc.update("delete from user_account where email = ?", DemoDataLoader.OPERATOR_EMAIL);
    }

    /** The three accounts with everything that hangs on them. */
    private void removeTheAccounts() {
        String users = "select id from user_account where email in ('" + String.join("', '", EMAILS) + "')";
        List<UUID> organizations = jdbc.queryForList("select organization_id from organization_membership where user_id in (" + users + ")",
                UUID.class);
        for (UUID organization : organizations) {
            String suppliers = "select id from supplier where organization_id = ?";
            jdbc.update("delete from purchase where organization_id = ?", organization);
            jdbc.update("delete from calculation where organization_id = ?", organization);
            jdbc.update("delete from cart_item where cart_id in (select id from cart where organization_id = ?)", organization);
            jdbc.update("delete from cart where organization_id = ?", organization);
            jdbc.update("delete from offer where supplier_id in (" + suppliers + ")", organization);
            jdbc.update("delete from delivery_zone_terms where supplier_id in (" + suppliers + ")", organization);
            jdbc.update("delete from delivery_terms where supplier_id in (" + suppliers + ")", organization);
            jdbc.update("delete from supplier_category where supplier_id in (" + suppliers + ")", organization);
            jdbc.update("delete from supplier where organization_id = ?", organization);
            jdbc.update("delete from branch where organization_id = ?", organization);
            jdbc.update("delete from organization_membership where organization_id = ?", organization);
            jdbc.update("delete from organization where id = ?", organization);
        }
        jdbc.update("delete from staff_member where user_id in (" + users + ")");
        jdbc.update("delete from user_account where email in ('" + String.join("', '", EMAILS) + "')");
    }

    private static final String DemoAccounts_CAFE = "Кафе «Самал»";
    private static final String DemoAccounts_SUPPLIER = "ТОО «Алма Продукт»";

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    private ApiClient login(String email, String password) throws Exception {
        ApiClient client = newClient();
        client.post("/api/auth/login", Map.of("email", email, "password", password)).andExpect(status().isOk());
        return client;
    }

    private UUID organizationOf(String email) {
        return jdbc.queryForObject("select m.organization_id from organization_membership m join user_account u on u.id = m.user_id "
                + "where u.email = ?", UUID.class, email);
    }

    @Test
    void theThreeAccountsAreMadeAndCanSignIn() throws Exception {
        assertThat(accounts.ensure(HOSTED_PASSWORD)).isTrue();

        for (String email : EMAILS) {
            login(email, HOSTED_PASSWORD);
        }
        assertThat(count("select count(*) from user_account where email in (?, ?, ?)", (Object[]) EMAILS)).isEqualTo(3);
        assertThat(jdbc.queryForObject("select display_name from user_account where email = ?", String.class, DemoAccounts.CAFE_EMAIL))
                .isEqualTo("Айгерим");
        assertThat(jdbc.queryForObject("select display_name from user_account where email = ?", String.class, DemoAccounts.SUPPLIER_EMAIL))
                .isEqualTo("Ержан");
        assertThat(jdbc.queryForObject("select display_name from user_account where email = ?", String.class, DemoAccounts.OPERATOR_EMAIL))
                .isEqualTo("Оператор OptiBuy");
        // the operator has no organization, the others own one
        assertThat(count("select count(*) from staff_member s join user_account u on u.id = s.user_id where u.email = ? and s.role = 'OPERATOR'",
                DemoAccounts.OPERATOR_EMAIL)).isEqualTo(1);
        assertThat(count("select count(*) from organization_membership m join user_account u on u.id = m.user_id where u.email = ?",
                DemoAccounts.OPERATOR_EMAIL)).isZero();
        assertThat(count("select count(*) from organization_membership m join user_account u on u.id = m.user_id "
                + "join organization o on o.id = m.organization_id where m.role = 'OWNER' and ((u.email = ? and o.type = 'CAFE' and o.name = ?) "
                + "or (u.email = ? and o.type = 'SUPPLIER' and o.name = ?))", DemoAccounts.CAFE_EMAIL, DemoAccounts_CAFE,
                DemoAccounts.SUPPLIER_EMAIL, DemoAccounts_SUPPLIER)).isEqualTo(2);
    }

    @Test
    void theCafeHasADefaultBranchInAZoneThatMostSuppliersServe() throws Exception {
        accounts.ensure(HOSTED_PASSWORD);
        UUID cafe = organizationOf(DemoAccounts.CAFE_EMAIL);

        ApiClient client = login(DemoAccounts.CAFE_EMAIL, HOSTED_PASSWORD);
        client.get("/api/organizations/" + cafe + "/branches").andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].isDefault").value(true))
                .andExpect(jsonPath("$[0].address.street").value("ул. Жибек Жолы"))
                .andExpect(jsonPath("$[0].address.building").value("50"));
        assertThat(count("select count(distinct t.supplier_id) from delivery_zone_terms t join delivery_zone z on z.id = t.zone_id "
                + "join branch b on b.delivery_zone_id = z.id where b.organization_id = ?", cafe)).isGreaterThanOrEqualTo(4);
    }

    @Test
    void theSupplierIsPublishedWithContactsTermsAndOffersTheCafeSees() throws Exception {
        accounts.ensure(HOSTED_PASSWORD);
        UUID supplierOrg = organizationOf(DemoAccounts.SUPPLIER_EMAIL);
        UUID cafe = organizationOf(DemoAccounts.CAFE_EMAIL);

        assertThat(count("select count(*) from supplier where organization_id = ? and verification_status = 'VERIFIED' "
                + "and published_at is not null and is_demo and jsonb_array_length(contacts) between 2 and 3", supplierOrg)).isEqualTo(1);
        assertThat(count("select count(*) from delivery_zone_terms t join supplier s on s.id = t.supplier_id where s.organization_id = ?",
                supplierOrg)).isEqualTo(4);
        assertThat(count("select count(*) from offer o join supplier s on s.id = o.supplier_id where s.organization_id = ? "
                + "and o.status = 'PUBLISHED' and o.visibility = 'PUBLIC' and o.is_demo and o.source_kind = 'DEMO' "
                + "and o.product_id is not null", supplierOrg)).isBetween(3, 8);

        // the cabinet of the supplier is not empty
        login(DemoAccounts.SUPPLIER_EMAIL, HOSTED_PASSWORD).get("/api/organizations/" + supplierOrg + "/supplier/offers")
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements", greaterThanOrEqualTo(3)));
        login(DemoAccounts.SUPPLIER_EMAIL, HOSTED_PASSWORD).get("/api/organizations/" + supplierOrg + "/supplier/profile")
                .andExpect(status().isOk());

        // and the café finds those offers in its catalog, with the supplier's name
        UUID product = jdbc.queryForObject("select o.product_id from offer o join supplier s on s.id = o.supplier_id "
                + "where s.organization_id = ? order by o.sku limit 1", UUID.class, supplierOrg);
        login(DemoAccounts.CAFE_EMAIL, HOSTED_PASSWORD)
                .get("/api/organizations/" + cafe + "/catalog/products/" + product + "/offers")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.supplier.name == 'ТОО «Алма Продукт»')]").isNotEmpty());
    }

    @Test
    void theOperatorReachesThePriceImportsOfAnUnmanagedSupplier() throws Exception {
        accounts.ensure(HOSTED_PASSWORD);
        UUID unmanaged = jdbc.queryForObject("select id from supplier where is_demo and organization_id is null order by name limit 1",
                UUID.class);

        login(DemoAccounts.OPERATOR_EMAIL, HOSTED_PASSWORD).get("/api/admin/suppliers/" + unmanaged + "/price-imports")
                .andExpect(status().isOk());
        // the café is not an operator: the admin area does not exist for it
        login(DemoAccounts.CAFE_EMAIL, HOSTED_PASSWORD).get("/api/admin/suppliers/" + unmanaged + "/price-imports")
                .andExpect(status().isNotFound());
    }

    @Test
    void aSecondRunChangesNothing() throws Exception {
        accounts.ensure(HOSTED_PASSWORD);
        String before = snapshot();
        String hash = jdbc.queryForObject("select password_hash from user_account where email = ?", String.class, DemoAccounts.CAFE_EMAIL);

        assertThat(accounts.ensure(HOSTED_PASSWORD)).isTrue();

        assertThat(snapshot()).isEqualTo(before);
        // an unchanged password is not hashed again
        assertThat(jdbc.queryForObject("select password_hash from user_account where email = ?", String.class, DemoAccounts.CAFE_EMAIL))
                .isEqualTo(hash);
    }

    private String snapshot() {
        return count("select count(*) from user_account where email in (?, ?, ?)", (Object[]) EMAILS) + "/"
                + count("select count(*) from organization where name in (?, ?)", DemoAccounts_CAFE, DemoAccounts_SUPPLIER) + "/"
                + count("select count(*) from organization_membership where user_id in (select id from user_account where email in (?, ?, ?))",
                        (Object[]) EMAILS)
                + "/" + count("select count(*) from branch b join organization o on o.id = b.organization_id where o.name = ?", DemoAccounts_CAFE)
                + "/" + count("select count(*) from offer o join supplier s on s.id = o.supplier_id where s.name = ?", DemoAccounts_SUPPLIER)
                + "/" + count("select count(*) from delivery_zone_terms t join supplier s on s.id = t.supplier_id where s.name = ?", DemoAccounts_SUPPLIER)
                + "/" + count("select count(*) from supplier where name = ?", DemoAccounts_SUPPLIER)
                + "/" + count("select count(*) from staff_member where user_id in (select id from user_account where email = ?)",
                        DemoAccounts.OPERATOR_EMAIL);
    }

    /**
     * Q-04: a typical basket of the café (milk, sugar, olive and sunflower oil, rice; 10 units each, extra volume allowed)
     * in the district of its branch gives a calculation that is complete, with a confirmed total.
     */
    @Test
    void aTypicalCafeBasketInTheCafesDistrictGivesAConfirmedTotal() throws Exception {
        accounts.ensure(HOSTED_PASSWORD);
        UUID cafe = organizationOf(DemoAccounts.CAFE_EMAIL);
        ApiClient client = login(DemoAccounts.CAFE_EMAIL, HOSTED_PASSWORD);

        String branches = body(client.get("/api/organizations/" + cafe + "/branches").andExpect(status().isOk()));
        String branch = JsonPath.read(branches, "$[0].id");
        String carts = "/api/organizations/" + cafe + "/carts";
        String cart = carts + "/" + JsonPath.read(body(client.post(carts, Map.of("branchId", branch))
                .andExpect(status().isCreated())), "$.id");
        client.send(HttpMethod.PUT, cart + "/constraints", Map.of("desiredDeliveryDate", LocalDate.now().plusDays(5).toString(),
                "supplierMode", "ANY", "selectedSupplierIds", List.of(), "excludedSupplierIds", List.of(), "maxSuppliers", 3,
                "version", cartVersion(client, cart))).andExpect(status().isOk());
        String[][] basket = {{"Молоко 3,2 % 1 л", "L"}, {"Сахар-песок 1 кг", "KG"}, {"Масло оливковое 500 мл", "L"},
                {"Масло подсолнечное рафинированное 1 л", "L"}, {"Рис длиннозёрный", "KG"}};
        for (String[] line : basket) {
            UUID product = jdbc.queryForObject("select id from product where is_demo and name_ru = ?", UUID.class, line[0]);
            client.post(cart + "/items", Map.of("kind", "CATALOG", "productId", product,
                    "quantity", Map.of("value", "10", "unit", line[1]), "allowOverbuy", true,
                    "cartVersion", cartVersion(client, cart))).andExpect(status().isCreated());
        }

        String calculation = body(client.post(cart + "/calculations", Map.of("cartVersion", cartVersion(client, cart)))
                .andExpect(status().isCreated()));
        assertThat((String) JsonPath.read(calculation, "$.outcome")).as(calculation).isEqualTo("COMPLETE");
        assertThat((Object) JsonPath.read(calculation, "$.variants[0].totals.total")).as(calculation).isNotNull();
        assertThat((Boolean) JsonPath.read(calculation, "$.variants[0].preliminary")).as(calculation).isFalse();
    }

    private static long cartVersion(ApiClient client, String cart) throws Exception {
        return ((Number) JsonPath.read(body(client.get(cart)), "$.version")).longValue();
    }

    @Test
    void aChangedPasswordIsHashedAgain() throws Exception {
        accounts.ensure(HOSTED_PASSWORD);
        String before = snapshot();
        String changed = "another hosted password 2";

        accounts.ensure(changed);

        for (String email : EMAILS) {
            login(email, changed);
            newClient().post("/api/auth/login", Map.of("email", email, "password", HOSTED_PASSWORD)).andExpect(status().isUnauthorized());
        }
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void withoutAPasswordNothingIsMade() {
        assertThat(accounts.ensure(null)).isFalse();
        assertThat(accounts.ensure("")).isFalse();
        assertThat(accounts.ensure("   ")).isFalse();

        assertThat(count("select count(*) from user_account where email in (?, ?, ?)", (Object[]) EMAILS)).isZero();
        assertThat(count("select count(*) from organization where name in (?, ?)", DemoAccounts_CAFE, DemoAccounts_SUPPLIER)).isZero();
    }
}
