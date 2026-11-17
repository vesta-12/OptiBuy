package kz.optibuy.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ActiveProfiles;

import com.jayway.jsonpath.JsonPath;

import kz.optibuy.IntegrationTestSupport;
import kz.optibuy.catalog.demo.DemoDataLoader;

/**
 * The demo base (M-04): it exists only in the profile {@code demo}, so this class runs in a context of its own, where the
 * loader has already run once at start-up. The database is shared with the other tests, so what the loader made is removed
 * when the class is done: no other test sees a demo supplier.
 */
@ActiveProfiles("demo")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DemoDataLoaderTests extends IntegrationTestSupport {

    @Autowired
    DemoDataLoader loader;

    @AfterAll
    void removeTheDemoBase() {
        jdbc.update("delete from offer where supplier_id in (select id from supplier where name like 'DEMO · %')");
        jdbc.update("delete from price_import_row where price_import_id in (select id from price_import where supplier_id in "
                + "(select id from supplier where is_demo))");
        jdbc.update("delete from price_import where supplier_id in (select id from supplier where is_demo)");
        jdbc.update("delete from delivery_zone_terms where supplier_id in (select id from supplier where is_demo)");
        jdbc.update("delete from delivery_terms where supplier_id in (select id from supplier where is_demo)");
        jdbc.update("delete from supplier_category where supplier_id in (select id from supplier where is_demo)");
        jdbc.update("delete from supplier where is_demo");
        jdbc.update("delete from product where is_demo");
        jdbc.update("delete from category where slug like 'demo-%'");
        jdbc.update("delete from delivery_zone where name_ru like '%район' and city = 'ALMATY' and name_ru in "
                + "('Алатауский район', 'Алмалинский район', 'Ауэзовский район', 'Бостандыкский район', 'Жетысуский район', "
                + "'Медеуский район', 'Наурызбайский район', 'Турксибский район')");
        jdbc.update("delete from staff_member where user_id in (select id from user_account where email = ?)",
                DemoDataLoader.OPERATOR_EMAIL);
        jdbc.update("delete from user_account where email = ?", DemoDataLoader.OPERATOR_EMAIL);
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    @Test
    void theBaseIsMadeOnceWithTheExpectedContents() {
        assertThat(count("select count(*) from category where slug like 'demo-%'")).isEqualTo(6);
        assertThat(count("select count(*) from category where slug like 'demo-%' and name_kk is not null")).isEqualTo(6);
        assertThat(count("select count(*) from category where slug = 'demo-dairy' and attribute_defs <> '[]'::jsonb")).isEqualTo(1);
        assertThat(count("select count(*) from delivery_zone where city = 'ALMATY' and name_ru like '%район' and archived = false"))
                .isGreaterThanOrEqualTo(8);
        assertThat(count("select count(*) from product where is_demo and review_status = 'VERIFIED' and not archived"))
                .isGreaterThanOrEqualTo(40);

        // five suppliers nobody manages, all invented and labelled so
        assertThat(count("select count(*) from supplier where is_demo")).isEqualTo(5);
        assertThat(count("select count(*) from supplier where is_demo and organization_id is null and verification_status = 'VERIFIED' "
                + "and published_at is not null and source_kind = 'DEMO' and source_label like 'Демо-данные%'")).isEqualTo(5);
        assertThat(count("select count(*) from supplier where is_demo and name like 'DEMO%'")).isEqualTo(5);

        // the operator is a user that nobody can sign in as
        assertThat(count("select count(*) from staff_member s join user_account u on u.id = s.user_id where u.email = ? "
                + "and s.role = 'OPERATOR'", DemoDataLoader.OPERATOR_EMAIL)).isEqualTo(1);
        String hash = jdbc.queryForObject("select password_hash from user_account where email = ?", String.class,
                DemoDataLoader.OPERATOR_EMAIL);
        assertThat(hash).startsWith("{bcrypt}$2a$10$").hasSize(8 + 60);
    }

    @Test
    void deliveryTermsAreVariedAndSomeDistrictsAreNotServed() {
        List<String> kinds = jdbc.queryForList("select distinct z.cost_kind from delivery_zone_terms z join supplier s on s.id = z.supplier_id "
                + "where s.is_demo", String.class);
        assertThat(kinds).containsExactlyInAnyOrder("FIXED", "FREE_FROM", "BY_AGREEMENT", "UNKNOWN");
        List<String> minimums = jdbc.queryForList("select distinct t.min_order_kind from delivery_terms t join supplier s on s.id = t.supplier_id "
                + "where s.is_demo", String.class);
        assertThat(minimums).containsExactlyInAnyOrder("NONE", "AMOUNT", "UNKNOWN");
        List<Integer> zonesPerSupplier = jdbc.queryForList("select count(*)::int from delivery_zone_terms z join supplier s on s.id = z.supplier_id "
                + "where s.is_demo group by s.id", Integer.class);
        assertThat(zonesPerSupplier).hasSize(5).anyMatch(zones -> zones < 8).anyMatch(zones -> zones == 8);
    }

    @Test
    void theOffersCameThroughTheImportAndAreAllDemo() {
        assertThat(count("select count(*) from price_import where supplier_id in (select id from supplier where is_demo) "
                + "and status = 'PUBLISHED' and target = 'SUPPLIER_PUBLIC'")).isEqualTo(5);
        // every row of every demo file is clean: all of them were published, none was left in an error
        List<Map<String, Object>> imports = jdbc.queryForList("select file_name, stats from price_import where supplier_id in "
                + "(select id from supplier where is_demo)");
        assertThat(imports).hasSize(5);
        for (Map<String, Object> imported : imports) {
            String stats = imported.get("stats").toString();
            int total = JsonPath.read(stats, "$.total");
            assertThat(total).as(imported.get("file_name").toString()).isGreaterThan(0);
            assertThat((int) JsonPath.read(stats, "$.errors")).as(stats).isZero();
            assertThat((int) JsonPath.read(stats, "$.excluded")).as(stats).isZero();
            assertThat((int) JsonPath.read(stats, "$.published")).as(stats).isEqualTo(total);
        }

        int offers = count("select count(*) from offer where supplier_id in (select id from supplier where name like 'DEMO · %')");
        assertThat(offers).isGreaterThanOrEqualTo(70);
        assertThat(count("select count(*) from offer where supplier_id in (select id from supplier where name like 'DEMO · %') and status = 'PUBLISHED' and source_kind = 'DEMO' "
                + "and visibility = 'PUBLIC' and price_import_id is not null")).isEqualTo(offers);
        // a few prices are unknown («цена по запросу»): they have no amount, no date and say so
        assertThat(count("select count(*) from offer where supplier_id in (select id from supplier where name like 'DEMO · %') and price_amount is null and price_status = 'UNKNOWN' "
                + "and price_updated_at is null")).isGreaterThanOrEqualTo(3);
        // packs of different kinds, with prices per pack and per unit; one supplier works in ml and g
        assertThat(count("select count(distinct pack_kind) from offer where supplier_id in (select id from supplier where name like 'DEMO · %')")).isGreaterThanOrEqualTo(4);
        assertThat(count("select count(*) from offer where supplier_id in (select id from supplier where name like 'DEMO · %') and price_per = 'PACK'")).isGreaterThan(0);
        assertThat(count("select count(*) from offer where supplier_id in (select id from supplier where name like 'DEMO · %') and price_per = 'KG'")).isGreaterThan(0);
        assertThat(count("select count(*) from offer o join supplier s on s.id = o.supplier_id where s.name like '%Гастро%' "
                + "and o.pack_content_unit in ('ML', 'G')")).isGreaterThan(0);
        // every offer of a known product is bound to a demo product, and the unit of the pack fits the product
        assertThat(count("select count(*) from offer o join product p on p.id = o.product_id where not p.is_demo and o.supplier_id in (select id from supplier where name like 'DEMO · %')")).isZero();
        assertThat(count("select count(*) from offer where supplier_id in (select id from supplier where name like 'DEMO · %') and product_id is not null")).isEqualTo(offers);
        // a price per box is still a price per box: nothing was turned into a price per piece
        assertThat(count("select count(*) from offer where supplier_id in (select id from supplier where name like 'DEMO · %') and price_per = 'PCS'")).isZero();
    }

    @Test
    void aSecondRunAddsNothing() {
        int offers = count("select count(*) from offer");
        int products = count("select count(*) from product where is_demo");
        int suppliers = count("select count(*) from supplier where is_demo");
        int imports = count("select count(*) from price_import");

        assertThat(loader.load()).isZero();

        assertThat(count("select count(*) from offer")).isEqualTo(offers);
        assertThat(count("select count(*) from product where is_demo")).isEqualTo(products);
        assertThat(count("select count(*) from supplier where is_demo")).isEqualTo(suppliers);
        assertThat(count("select count(*) from price_import")).isEqualTo(imports);
        assertThat(count("select count(*) from user_account where email = ?", DemoDataLoader.OPERATOR_EMAIL)).isEqualTo(1);
    }

    @Test
    void aCafeFindsDemoProductsWithOffersInTheCatalog() throws Exception {
        TestUser cafe = registerAndLogin("demo-cafe");
        UUID org = createOrganization(cafe, "Cafe", "CAFE");

        // the database is shared: other tests leave plenty of products called «Молоко…» with offers, and a page holds 20, so the
        // search is by the full demo name; it still goes through the real catalog and finds only products with visible offers
        String found = body(cafe.client().get("/api/organizations/" + org + "/catalog/products?q=Молоко 3,2 % 1 л&onlyWithOffers=true")
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements", greaterThanOrEqualTo(1))));
        List<String> names = JsonPath.read(found, "$.items[?(@.name=='Молоко 3,2 % 1 л')].id");
        assertThat(names).hasSize(1);
        UUID milk = UUID.fromString(names.getFirst());
        List<Integer> offerCounts = JsonPath.read(found, "$.items[?(@.name=='Молоко 3,2 % 1 л')].offers.count");
        assertThat(offerCounts.getFirst()).isGreaterThanOrEqualTo(2);

        // the same search by the Kazakh name, and the offers of the product: from several suppliers, all marked as demo data
        cafe.client().get("/api/organizations/" + org + "/catalog/products?q=Сүт&onlyWithOffers=true").andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements", greaterThanOrEqualTo(3)));
        String offers = body(cafe.client().get("/api/organizations/" + org + "/catalog/products/" + milk + "/offers")
                .andExpect(status().isOk()));
        List<Object> items = JsonPath.read(offers, "$.items");
        assertThat(items.size()).isGreaterThanOrEqualTo(2);
        List<String> sources = JsonPath.read(offers, "$.items[*].source.kind");
        assertThat(sources).allMatch("DEMO"::equals);
        List<Boolean> demo = JsonPath.read(offers, "$.items[*].isDemo");
        assertThat(demo).allMatch(Boolean.TRUE::equals);
    }
}
