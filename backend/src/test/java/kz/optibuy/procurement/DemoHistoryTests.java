package kz.optibuy.procurement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import com.jayway.jsonpath.JsonPath;

import kz.optibuy.ApiClient;
import kz.optibuy.IntegrationTestSupport;
import kz.optibuy.analytics.demo.DemoAnalyticsFacts;
import kz.optibuy.procurement.demo.DemoPurchases;

/**
 * The made-up history of the hosted stand: purchases through the real services (D-40 screens of the café and of the supplier have
 * numbers) and the daily facts that go with them. Both runners run once at the start of the context, where the switch is on;
 * this class then looks at what they made. The database is shared with the other tests, so everything is removed when the class
 * is done.
 */
@ActiveProfiles("demo")
@TestPropertySource(properties = {"optibuy.demo.accounts.password=" + DemoHistoryTests.HOSTED_PASSWORD,
        "optibuy.demo.history.enabled=true"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DemoHistoryTests extends IntegrationTestSupport {

    static final String HOSTED_PASSWORD = "hosted history password 1";
    private static final String CAFE = "cafe@optibuy.local";
    private static final String SUPPLIER = "supplier@optibuy.local";
    private static final List<String> USERS = List.of(CAFE, SUPPLIER, "cafe2@optibuy.local", "supplier2@optibuy.local", "demo-cafe-1@optibuy.local",
            "demo-cafe-2@optibuy.local", "demo-cafe-3@optibuy.local", "demo-cafe-4@optibuy.local");

    /** The organizations of the demo cafés: other tests of the shared database make purchases of their own. */
    private static final String DEMO_CAFES = "select m.organization_id from organization_membership m join user_account u on u.id = m.user_id "
            + "where u.email in ('cafe@optibuy.local', 'demo-cafe-1@optibuy.local', 'demo-cafe-2@optibuy.local', "
            + "'demo-cafe-3@optibuy.local', 'demo-cafe-4@optibuy.local')";

    @Autowired
    DemoPurchases demoPurchases;

    @Autowired
    DemoAnalyticsFacts demoFacts;

    private static String in(List<String> values) {
        return "'" + String.join("', '", values) + "'";
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    private UUID organizationOf(String email) {
        return jdbc.queryForObject("select m.organization_id from organization_membership m join user_account u on u.id = m.user_id "
                + "where u.email = ?", UUID.class, email);
    }

    private ApiClient login(String email) throws Exception {
        ApiClient client = newClient();
        client.post("/api/auth/login", Map.of("email", email, "password", HOSTED_PASSWORD)).andExpect(status().isOk());
        return client;
    }

    @AfterAll
    void removeEverything() {
        String users = "select id from user_account where email in (" + in(USERS) + ")";
        List<UUID> organizations = jdbc.queryForList("select organization_id from organization_membership where user_id in (" + users + ")",
                UUID.class);
        for (UUID organization : organizations) {
            String purchases = "select id from purchase where organization_id = ?";
            jdbc.update("delete from sub_order_event where sub_order_id in (select id from sub_order where purchase_id in (" + purchases + "))",
                    organization);
            jdbc.update("delete from sub_order where purchase_id in (" + purchases + ")", organization);
            jdbc.update("delete from purchase where organization_id = ?", organization);
            jdbc.update("delete from calculation where organization_id = ?", organization);
            jdbc.update("delete from analytics_supplier_daily where cafe_organization_id = ?", organization);
            jdbc.update("delete from analytics_supplier_daily where supplier_id in (select id from supplier where organization_id = ?)",
                    organization);
            jdbc.update("delete from cafe_activity_daily where organization_id = ?", organization);
            jdbc.update("delete from cart_line where cart_id in (select id from cart where organization_id = ?)", organization);
            jdbc.update("delete from cart_item where cart_id in (select id from cart where organization_id = ?)", organization);
            jdbc.update("delete from cart where organization_id = ?", organization);
        }
        // the purchases and carts of every café are gone before any supplier, offer or branch goes
        for (UUID organization : organizations) {
            // supplier2@ manages a supplier of the base: it goes back to nobody and is removed with the base below
            jdbc.update("update supplier set organization_id = null where organization_id = ? and is_demo", organization);
            String suppliers = "select id from supplier where organization_id = ?";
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
        jdbc.update("delete from user_account where email in (" + in(USERS) + ")");
        // the base of the loader, as DemoAccountsTests removes it
        jdbc.update("delete from cart_item where product_id in (select id from product where is_demo)");
        jdbc.update("delete from cart_line where offer_id in (select id from offer where supplier_id in (select id from supplier where is_demo))");
        jdbc.update("delete from offer where supplier_id in (select id from supplier where is_demo)");
        jdbc.update("delete from price_import_row where price_import_id in (select id from price_import where supplier_id in "
                + "(select id from supplier where is_demo))");
        jdbc.update("delete from price_import where supplier_id in (select id from supplier where is_demo)");
        jdbc.update("delete from delivery_zone_terms where supplier_id in (select id from supplier where is_demo)");
        jdbc.update("delete from delivery_terms where supplier_id in (select id from supplier where is_demo)");
        jdbc.update("delete from supplier_category where supplier_id in (select id from supplier where is_demo)");
        jdbc.update("delete from analytics_supplier_daily where supplier_id in (select id from supplier where is_demo)");
        jdbc.update("delete from supplier where is_demo");
        jdbc.update("delete from product where is_demo");
        jdbc.update("delete from category where slug like 'demo-%'");
        jdbc.update("delete from delivery_zone where name_ru like '%район' and city = 'ALMATY' "
                + "and not exists (select 1 from branch where delivery_zone_id = delivery_zone.id) and name_ru in "
                + "('Алатауский район', 'Алмалинский район', 'Ауэзовский район', 'Бостандыкский район', 'Жетысуский район', "
                + "'Медеуский район', 'Наурызбайский район', 'Турксибский район')");
        jdbc.update("delete from staff_member where user_id in (select id from user_account where email = 'operator@optibuy.local')");
        jdbc.update("delete from user_account where email = 'operator@optibuy.local'");
    }

    @Test
    void theCafeHasAYearOfInsights() throws Exception {
        UUID cafe = organizationOf(CAFE);

        String year = body(login(CAFE).get("/api/organizations/" + cafe + "/insights?year=2025").andExpect(status().isOk()));

        assertThat((Integer) JsonPath.read(year, "$.purchases")).as(year).isGreaterThanOrEqualTo(30);
        assertThat((List<?>) JsonPath.read(year, "$.topProducts")).isNotEmpty();
        assertThat(new java.math.BigDecimal(JsonPath.read(year, "$.activeMinutes").toString())).isPositive();
        assertThat((Object) JsonPath.read(year, "$.medianPurchaseMinutes")).isNotNull();
        List<Map<String, Object>> months = JsonPath.read(year, "$.byMonth");
        assertThat(months).hasSize(12);
        months.forEach(month -> assertThat(((Number) month.get("purchases")).intValue()).as(month.toString()).isPositive());
    }

    @Test
    void theSupplierSeesFunnelCafesAndPairs() throws Exception {
        UUID supplierOrganization = organizationOf(SUPPLIER);

        String statistics = body(login(SUPPLIER).get("/api/organizations/" + supplierOrganization + "/supplier/analytics")
                .andExpect(status().isOk()));

        assertThat((Integer) JsonPath.read(statistics, "$.funnel.profileViews")).as(statistics).isPositive();
        assertThat((Integer) JsonPath.read(statistics, "$.funnel.orders")).as(statistics).isPositive();
        assertThat((Integer) JsonPath.read(statistics, "$.cafes.ordered")).as(statistics).isGreaterThanOrEqualTo(3);
        assertThat((List<?>) JsonPath.read(statistics, "$.pairs")).as(statistics).isNotEmpty();
    }

    @Test
    void aSecondRunChangesNothing() {
        int purchases = count("select count(*) from purchase");
        int facts = count("select count(*) from analytics_supplier_daily");

        assertThat(demoPurchases.seed()).isZero();
        assertThat(demoFacts.seed()).isZero();

        assertThat(count("select count(*) from purchase")).isEqualTo(purchases);
        assertThat(count("select count(*) from analytics_supplier_daily")).isEqualTo(facts);
        assertThat(purchases).isGreaterThan(0);
    }

    @Test
    void nothingIsDatedInTheFuture() {
        assertThat(count("select count(*) from purchase where created_at >= now()")).isZero();
        assertThat(count("select count(*) from sub_order where created_at >= now() or updated_at >= now()")).isZero();
        assertThat(count("select count(*) from sub_order_event where at >= now()")).isZero();
        assertThat(count("select count(*) from purchase where cart_started_at >= created_at and organization_id in (" + DEMO_CAFES + ")"))
                .isZero();
        assertThat(count("select count(*) from analytics_supplier_daily where day > (now() at time zone 'Asia/Almaty')::date")).isZero();
        assertThat(count("select count(*) from cart where created_at >= now() or updated_at >= now()")).isZero();
    }
}
