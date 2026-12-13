package kz.optibuy.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
    private static final String[] EMAILS = {DemoAccounts.CAFE_EMAIL, DemoAccounts.CAFE2_EMAIL, DemoAccounts.SUPPLIER_EMAIL,
            DemoAccounts.SUPPLIER2_EMAIL};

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
        jdbc.update("delete from cart_line where offer_id in (select id from offer where supplier_id in (select id from supplier where is_demo))");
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
            // the supplier of the base that the organization of supplier2@ managed goes back to nobody; the others are deleted
            jdbc.update("update supplier set organization_id = null where organization_id = ? and name = ?", organization,
                    DemoAccounts_MANAGED);
            String suppliers = "select id from supplier where organization_id = ?";
            jdbc.update("delete from purchase where organization_id = ?", organization);
            jdbc.update("delete from calculation where organization_id = ?", organization);
            jdbc.update("delete from cart_line where cart_id in (select id from cart where organization_id = ?)", organization);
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
        jdbc.update("delete from user_account where email in ('" + String.join("', '", EMAILS) + "')");
    }

    private static final String DemoAccounts_CAFE = "Кафе «Самал»";
    private static final String DemoAccounts_SUPPLIER = "ТОО «Алма Продукт»";
    private static final String DemoAccounts_MANAGED = "Фреш Маркет";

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
    void theFourAccountsAreMadeAndCanSignInAndThereIsNoOperator() throws Exception {
        assertThat(accounts.ensure(HOSTED_PASSWORD)).isTrue();

        for (String email : EMAILS) {
            login(email, HOSTED_PASSWORD);
        }
        assertThat(count("select count(*) from user_account where email in (?, ?, ?, ?)", (Object[]) EMAILS)).isEqualTo(4);
        assertThat(count("select count(*) from user_account where email = 'operator@optibuy.local'")).isZero();
        assertThat(count("select count(*) from staff_member s join user_account u on u.id = s.user_id where u.email in (?, ?, ?, ?)",
                (Object[]) EMAILS)).isZero();
        assertThat(jdbc.queryForObject("select display_name from user_account where email = ?", String.class, DemoAccounts.CAFE_EMAIL))
                .isEqualTo("Айгерим");
        assertThat(jdbc.queryForObject("select display_name from user_account where email = ?", String.class, DemoAccounts.SUPPLIER_EMAIL))
                .isEqualTo("Ержан");
        assertThat(count("select count(*) from organization_membership m join user_account u on u.id = m.user_id "
                + "join organization o on o.id = m.organization_id where m.role = 'OWNER' and ((u.email = ? and o.type = 'CAFE' and o.name = ?) "
                + "or (u.email = ? and o.type = 'SUPPLIER' and o.name = ?))", DemoAccounts.CAFE_EMAIL, DemoAccounts_CAFE,
                DemoAccounts.SUPPLIER_EMAIL, DemoAccounts_SUPPLIER)).isEqualTo(2);
    }

    @Test
    void theSecondCafeIsAnotherOrganizationWithABranchInAnotherDistrict() throws Exception {
        accounts.ensure(HOSTED_PASSWORD);
        UUID first = organizationOf(DemoAccounts.CAFE_EMAIL);
        UUID second = organizationOf(DemoAccounts.CAFE2_EMAIL);

        assertThat(second).isNotEqualTo(first);
        login(DemoAccounts.CAFE2_EMAIL, HOSTED_PASSWORD).get("/api/organizations/" + second + "/branches").andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].isDefault").value(true));
        assertThat(count("select count(distinct b.delivery_zone_id) from branch b where b.organization_id in (?, ?)", first, second))
                .isEqualTo(2);
        // the first café has no access to the second
        login(DemoAccounts.CAFE_EMAIL, HOSTED_PASSWORD).get("/api/organizations/" + second + "/branches").andExpect(status().isNotFound());
    }

    @Test
    void theSecondSupplierManagesFreshMarketWithItsWholeCatalog() throws Exception {
        accounts.ensure(HOSTED_PASSWORD);
        UUID organization = organizationOf(DemoAccounts.SUPPLIER2_EMAIL);

        assertThat(count("select count(*) from supplier where organization_id = ? and name = ? and is_demo", organization, DemoAccounts_MANAGED))
                .isEqualTo(1);
        assertThat(count("select count(*) from organization_membership where organization_id = ? and role = 'OWNER'", organization)).isEqualTo(1);
        login(DemoAccounts.SUPPLIER2_EMAIL, HOSTED_PASSWORD).get("/api/organizations/" + organization + "/supplier/offers?size=100")
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements", greaterThanOrEqualTo(20)));
        // the first supplier does not see it
        login(DemoAccounts.SUPPLIER_EMAIL, HOSTED_PASSWORD).get("/api/organizations/" + organization + "/supplier/offers")
                .andExpect(status().isNotFound());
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
                supplierOrg)).isEqualTo(8);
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
        return count("select count(*) from user_account where email in (?, ?, ?, ?)", (Object[]) EMAILS) + "/"
                + count("select count(*) from organization where name in (?, ?)", DemoAccounts_CAFE, DemoAccounts_SUPPLIER) + "/"
                + count("select count(*) from organization_membership where user_id in (select id from user_account where email in (?, ?, ?, ?))",
                        (Object[]) EMAILS)
                + "/" + count("select count(*) from branch b join organization o on o.id = b.organization_id where o.name = ?", DemoAccounts_CAFE)
                + "/" + count("select count(*) from offer o join supplier s on s.id = o.supplier_id where s.name = ?", DemoAccounts_SUPPLIER)
                + "/" + count("select count(*) from delivery_zone_terms t join supplier s on s.id = t.supplier_id where s.name = ?", DemoAccounts_SUPPLIER)
                + "/" + count("select count(*) from supplier where name = ?", DemoAccounts_SUPPLIER)
                + "/" + count("select count(*) from supplier where organization_id is not null and is_demo");
    }

    /**
     * Q-04, D-33: a typical basket of the café (milk, sugar, olive and sunflower oil, rice; an offer of each in stock at one of
     * the three suppliers with known terms) in the district of its branch has a preview with a known total and nothing blocked.
     */
    @Test
    void aTypicalCafeBasketInTheCafesDistrictGivesAKnownTotal() throws Exception {
        accounts.ensure(HOSTED_PASSWORD);
        UUID cafe = organizationOf(DemoAccounts.CAFE_EMAIL);
        ApiClient client = login(DemoAccounts.CAFE_EMAIL, HOSTED_PASSWORD);

        String branches = body(client.get("/api/organizations/" + cafe + "/branches").andExpect(status().isOk()));
        String branch = JsonPath.read(branches, "$[0].id");
        String[] basket = {"Молоко 3,2 % 1 л", "Сахар-песок 1 кг", "Масло оливковое 500 мл",
                "Масло подсолнечное рафинированное 1 л", "Рис длиннозёрный"};
        for (String name : basket) {
            UUID product = jdbc.queryForObject("select id from product where is_demo and name_ru = ?", UUID.class, name);
            String offers = body(client.get("/api/organizations/" + cafe + "/catalog/products/" + product + "/offers?branchId=" + branch)
                    .andExpect(status().isOk()));
            List<String> usable = JsonPath.read(offers, "$.items[?(@.price.amount != null && @.availability == 'CONFIRMED' "
                    + "&& @.zoneCoverage == 'YES' && @.supplier.name in ['Фреш Маркет', 'ОптТорг Алматы', 'Универсам Опт'])].id");
            assertThat(usable).as(name).isNotEmpty();
            client.send(HttpMethod.PUT, "/api/organizations/" + cafe + "/cart/lines/" + usable.getFirst() + "?branchId=" + branch,
                    Map.of("quantity", "2")).andExpect(status().isOk());
        }

        String preview = body(client.post("/api/organizations/" + cafe + "/cart/checkout-preview?branchId=" + branch, null)
                .andExpect(status().isOk()));
        assertThat((Object) JsonPath.read(preview, "$.plans[0].totals.total")).as(preview).isNotNull();
        assertThat((List<?>) JsonPath.read(preview, "$.blockedOfferIds")).isEmpty();
    }

    /** D-42: an account that exists is never touched again; what its owner changed is theirs. */
    @Test
    void anExistingAccountIsNeverTouchedAgain() throws Exception {
        accounts.ensure(HOSTED_PASSWORD);
        UUID supplierOrg = organizationOf(DemoAccounts.SUPPLIER_EMAIL);
        UUID cafe = organizationOf(DemoAccounts.CAFE_EMAIL);
        UUID managing = organizationOf(DemoAccounts.SUPPLIER2_EMAIL);
        String hash = jdbc.queryForObject("select password_hash from user_account where email = ?", String.class, DemoAccounts.CAFE_EMAIL);
        jdbc.update("update user_account set display_name = 'Новое имя' where email = ?", DemoAccounts.CAFE_EMAIL);
        jdbc.update("update supplier set published_at = null where organization_id = ?", supplierOrg);
        jdbc.update("update supplier set contacts = '[]'::jsonb where organization_id = ?", supplierOrg);
        jdbc.update("delete from delivery_zone_terms where supplier_id in (select id from supplier where organization_id = ?)", supplierOrg);
        jdbc.update("delete from offer where supplier_id in (select id from supplier where organization_id = ?) and sku = 'AP-001'", supplierOrg);
        jdbc.update("update branch set name = 'Переименован' where organization_id = ?", cafe);
        jdbc.update("update supplier set organization_id = null where organization_id = ?", managing);
        int offers = count("select count(*) from offer o join supplier s on s.id = o.supplier_id where s.organization_id = ?", supplierOrg);

        // another password and a second start: the first accounts keep what they have
        accounts.ensure("another hosted password 2");

        assertThat(jdbc.queryForObject("select password_hash from user_account where email = ?", String.class, DemoAccounts.CAFE_EMAIL))
                .isEqualTo(hash);
        login(DemoAccounts.CAFE_EMAIL, HOSTED_PASSWORD);
        newClient().post("/api/auth/login", Map.of("email", DemoAccounts.CAFE_EMAIL, "password", "another hosted password 2"))
                .andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("select display_name from user_account where email = ?", String.class, DemoAccounts.CAFE_EMAIL))
                .isEqualTo("Новое имя");
        assertThat(count("select count(*) from supplier where organization_id = ? and published_at is null", supplierOrg)).isEqualTo(1);
        assertThat(count("select count(*) from supplier where organization_id = ? and jsonb_array_length(contacts) = 0", supplierOrg)).isEqualTo(1);
        assertThat(count("select count(*) from delivery_zone_terms t join supplier s on s.id = t.supplier_id where s.organization_id = ?",
                supplierOrg)).isZero();
        assertThat(count("select count(*) from offer o join supplier s on s.id = o.supplier_id where s.organization_id = ?", supplierOrg))
                .isEqualTo(offers);
        assertThat(count("select count(*) from branch where organization_id = ? and name = 'Переименован'", cafe)).isEqualTo(1);
        assertThat(count("select count(*) from supplier where organization_id = ? and is_demo", managing)).isZero();
    }

    @Test
    void withoutAPasswordNothingIsMade() {
        assertThat(accounts.ensure(null)).isFalse();
        assertThat(accounts.ensure("")).isFalse();
        assertThat(accounts.ensure("   ")).isFalse();

        assertThat(count("select count(*) from user_account where email in (?, ?, ?, ?)", (Object[]) EMAILS)).isZero();
        assertThat(count("select count(*) from organization where name in (?, ?)", DemoAccounts_CAFE, DemoAccounts_SUPPLIER)).isZero();
    }
}
