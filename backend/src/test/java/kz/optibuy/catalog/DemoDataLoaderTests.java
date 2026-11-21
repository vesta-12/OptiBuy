package kz.optibuy.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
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
        // the Q-01 test puts demo products into needs of its own
        jdbc.update("delete from cart_item where product_id in (select id from product where is_demo)");
        jdbc.update("delete from cart_line where offer_id in (select id from offer where supplier_id in "
                + "(select id from supplier where is_demo))");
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

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    @Test
    void theBaseIsMadeOnceWithTheExpectedContents() {
        // six with the first demo base, thirteen more with D-32
        assertThat(count("select count(*) from category where slug like 'demo-%'")).isEqualTo(19);
        assertThat(count("select count(*) from category where slug like 'demo-%' and name_kk is not null")).isEqualTo(19);
        assertThat(count("select count(*) from category where slug like 'demo-%' and attribute_defs = '[]'::jsonb")).isEqualTo(17);
        assertThat(count("select count(*) from category where slug = 'demo-dairy' and attribute_defs <> '[]'::jsonb")).isEqualTo(1);
        assertThat(count("select count(*) from delivery_zone where city = 'ALMATY' and name_ru like '%район' and archived = false"))
                .isGreaterThanOrEqualTo(8);
        assertThat(count("select count(*) from product where is_demo and review_status = 'VERIFIED' and not archived"))
                .isGreaterThanOrEqualTo(40);

        // five suppliers nobody manages, flagged is_demo / DEMO inside and neutral outside (D-29)
        assertThat(count("select count(*) from supplier where is_demo")).isEqualTo(5);
        assertThat(count("select count(*) from supplier where is_demo and organization_id is null and verification_status = 'VERIFIED' "
                + "and published_at is not null and source_kind = 'DEMO' and source_label = 'Прайс поставщика'")).isEqualTo(5);
        assertThat(count("select count(*) from supplier where is_demo and name ~* 'demo|демо'")).isZero();

        // the operator is a user that nobody can sign in as
        assertThat(count("select count(*) from staff_member s join user_account u on u.id = s.user_id where u.email = ? "
                + "and s.role = 'OPERATOR'", DemoDataLoader.OPERATOR_EMAIL)).isEqualTo(1);
        String hash = jdbc.queryForObject("select password_hash from user_account where email = ?", String.class,
                DemoDataLoader.OPERATOR_EMAIL);
        assertThat(hash).startsWith("{bcrypt}$2a$10$").hasSize(8 + 60);
    }

    @Test
    void aBaseMadeBeforeD32GetsTheNewCategoriesOnTheNextStartAndNothingTwice() {
        String thirteen = "('demo-cheese', 'demo-eggs', 'demo-seafood', 'demo-deli', 'demo-greens', 'demo-bakery', 'demo-confectionery', "
                + "'demo-spices', 'demo-canned', 'demo-frozen', 'demo-coffee-tea', 'demo-packaging', 'demo-household')";
        List<java.util.UUID> six = jdbc.queryForList("select id from category where slug in ('demo-dairy', 'demo-produce', 'demo-grocery', "
                + "'demo-meat', 'demo-oils', 'demo-drinks') order by slug", java.util.UUID.class);
        jdbc.update("delete from category where slug in " + thirteen);
        assertThat(count("select count(*) from category where slug like 'demo-%'")).isEqualTo(6);

        loader.load();
        assertThat(count("select count(*) from category where slug in " + thirteen)).isEqualTo(13);
        assertThat(count("select count(*) from category where slug like 'demo-%'")).isEqualTo(19);
        assertThat(count("select count(*) from supplier where is_demo")).isEqualTo(5);

        loader.load();
        assertThat(count("select count(*) from category where slug like 'demo-%'")).isEqualTo(19);
        assertThat(jdbc.queryForList("select id from category where slug in ('demo-dairy', 'demo-produce', 'demo-grocery', "
                + "'demo-meat', 'demo-oils', 'demo-drinks') order by slug", java.util.UUID.class)).isEqualTo(six);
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

        int offers = count("select count(*) from offer where supplier_id in (select id from supplier where is_demo)");
        assertThat(offers).isGreaterThanOrEqualTo(70);
        assertThat(count("select count(*) from offer where supplier_id in (select id from supplier where is_demo) and status = 'PUBLISHED' and source_kind = 'DEMO' "
                + "and visibility = 'PUBLIC' and price_import_id is not null")).isEqualTo(offers);
        // a few prices are unknown («цена по запросу»): they have no amount, no date and say so
        assertThat(count("select count(*) from offer where supplier_id in (select id from supplier where is_demo) and price_amount is null and price_status = 'UNKNOWN' "
                + "and price_updated_at is null")).isGreaterThanOrEqualTo(3);
        // packs of different kinds, with prices per pack and per unit; one supplier works in ml and g
        assertThat(count("select count(distinct pack_kind) from offer where supplier_id in (select id from supplier where is_demo)")).isGreaterThanOrEqualTo(4);
        assertThat(count("select count(*) from offer where supplier_id in (select id from supplier where is_demo) and price_per = 'PACK'")).isGreaterThan(0);
        assertThat(count("select count(*) from offer where supplier_id in (select id from supplier where is_demo) and price_per = 'KG'")).isGreaterThan(0);
        assertThat(count("select count(*) from offer o join supplier s on s.id = o.supplier_id where s.name like '%Гастро%' "
                + "and o.pack_content_unit in ('ML', 'G')")).isGreaterThan(0);
        // every offer of a known product is bound to a demo product, and the unit of the pack fits the product
        assertThat(count("select count(*) from offer o join product p on p.id = o.product_id where not p.is_demo and o.supplier_id in (select id from supplier where is_demo)")).isZero();
        assertThat(count("select count(*) from offer where supplier_id in (select id from supplier where is_demo) and product_id is not null")).isEqualTo(offers);
        // a price per box is still a price per box: nothing was turned into a price per piece
        assertThat(count("select count(*) from offer where supplier_id in (select id from supplier where is_demo) and price_per = 'PCS'")).isZero();
    }

    private static final String WORDS = "демо|demo|вымышл|выдуман|ойдан|тестов";

    /** D-29: the flag is inside (is_demo, source_kind), nothing a viewer reads says it. */
    @Test
    void vegetablesAndMeatAreSoldByWeightPerKgAndNothingElseIs() {
        List<Map<String, Object>> weighed = jdbc.queryForList("select o.price_per, o.weight_step, o.weight_min, c.slug from offer o "
                + "join product p on p.id = o.product_id join category c on c.id = p.category_id where o.is_demo and o.sold_by_weight");
        assertThat(weighed).isNotEmpty();
        assertThat(weighed).allSatisfy(row -> {
            assertThat(row.get("price_per")).isEqualTo("KG");
            assertThat(row.get("slug")).isIn("demo-produce", "demo-meat");
            assertThat(((java.math.BigDecimal) row.get("weight_step")).compareTo(new java.math.BigDecimal("0.5"))).isZero();
            assertThat(((java.math.BigDecimal) row.get("weight_min")).compareTo(java.math.BigDecimal.ONE)).isZero();
        });
        assertThat(jdbc.queryForObject("select count(*) from offer o join product p on p.id = o.product_id join category c on c.id = p.category_id "
                + "where o.is_demo and not o.sold_by_weight and c.slug in ('demo-produce', 'demo-meat') and o.pack_content_unit = 'KG'",
                Long.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from offer where is_demo and sold_by_weight and price_per = 'PACK'", Long.class)).isZero();
    }

    @Test
    void severalCommonProductsAreOfferedInTheSamePackByTwoOrMoreSuppliers() {
        Long products = jdbc.queryForObject("select count(*) from (select o.product_id from offer o where o.is_demo and o.status = 'PUBLISHED' "
                + "and o.product_id is not null and not o.sold_by_weight group by o.product_id, o.pack_kind, o.pack_inner_count, "
                + "o.pack_content_value, o.pack_content_unit having count(distinct o.supplier_id) >= 2) shared", Long.class);
        assertThat(products).isGreaterThanOrEqualTo(3);
    }

    @Test
    void noTextOfTheBaseSaysItIsDemo() {
        assertThat(count("select count(*) from supplier where is_demo and (name ~* ? or legal_name ~* ? or description_ru ~* ? "
                + "or description_kk ~* ? or source_label ~* ? or contacts::text ~* ?)", WORDS, WORDS, WORDS, WORDS, WORDS, WORDS)).isZero();
        assertThat(count("select count(*) from delivery_terms t join supplier s on s.id = t.supplier_id where s.is_demo "
                + "and (t.notes_ru ~* ? or t.notes_kk ~* ? or t.source_label ~* ?)", WORDS, WORDS, WORDS)).isZero();
        assertThat(count("select count(*) from offer where is_demo and source_label ~* ?", WORDS)).isZero();
        assertThat(count("select count(*) from product where is_demo and (name_ru ~* ? or name_kk ~* ? or brand ~* ?)",
                WORDS, WORDS, WORDS)).isZero();
        assertThat(count("select count(*) from user_account where email = ? and display_name ~* ?", DemoDataLoader.OPERATOR_EMAIL, WORDS))
                .isZero();
        // and the flag is still there
        assertThat(count("select count(*) from supplier where is_demo and source_kind = 'DEMO'")).isEqualTo(5);
    }

    /** D-29: a base made before the labels were neutral is renamed in place at the start; a second start changes nothing. */
    @Test
    void aBaseMadeBeforeD29IsRenamedInPlace() {
        String[][] legacy = {{"Фреш Маркет", "ТОО «Фреш Маркет (демо)»"}, {"ОптТорг Алматы", "ТОО «ОптТорг Алматы (демо)»"}};
        String label = "Демо-данные OptiBuy: вымышленный поставщик, цены выдуманы";
        for (String[] pair : legacy) {
            jdbc.update("update supplier set name = ?, legal_name = ?, source_label = ?, "
                    + "description_ru = description_ru || ' Вымышленный поставщик для демонстрации.', "
                    + "contacts = replace(contacts::text, '\"label\": \"WhatsApp\"', '\"label\": \"WhatsApp (демо)\"')::jsonb "
                    + "where is_demo and name = ?", "DEMO · " + pair[0], pair[1], label, pair[0]);
        }
        jdbc.update("update delivery_terms set source_label = ?, notes_ru = notes_ru || ' Демо-условия.' where supplier_id in "
                + "(select id from supplier where is_demo and name like 'DEMO · %')", label);
        jdbc.update("update offer set source_label = ? where is_demo and supplier_id in (select id from supplier where name like 'DEMO · %')", label);
        jdbc.update("update product set brand = 'Демо Ферма' where is_demo and brand = 'Ферма Алатау'");
        jdbc.update("update user_account set display_name = 'Демо-оператор' where email = ?", DemoDataLoader.OPERATOR_EMAIL);
        assertThat(count("select count(*) from supplier where is_demo and name like 'DEMO · %'")).isEqualTo(2);

        assertThat(loader.load()).isZero();

        assertThat(count("select count(*) from supplier where is_demo")).isEqualTo(5);
        assertThat(count("select count(*) from supplier where is_demo and name in ('Фреш Маркет', 'ОптТорг Алматы') "
                + "and legal_name not like '%демо%' and source_label = 'Прайс поставщика' and description_ru not like '%Вымышленный%'"))
                .isEqualTo(2);
        noTextOfTheBaseSaysItIsDemo();
        int products = count("select count(*) from product where is_demo");
        assertThat(loader.load()).isZero();
        assertThat(count("select count(*) from product where is_demo")).isEqualTo(products);
        assertThat(count("select count(*) from supplier where is_demo")).isEqualTo(5);
    }

    /** The Maven working directory of the tests is {@code backend/}. */
    private static final Path IMAGES = Path.of("..", "frontend", "public", "product-images");

    /** name_ru of every prepared product to its picture slug: the last column of {@code products.csv}. */
    private static Map<String, String> pictureSlugs() throws IOException {
        Map<String, String> slugs = new LinkedHashMap<>();
        try (var in = DemoDataLoaderTests.class.getResourceAsStream("/demo/products.csv")) {
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            text.lines().skip(1).filter(line -> !line.isBlank()).forEach(line -> {
                String[] cells = line.split(";", -1);
                slugs.put(cells[1], cells[6]);
            });
        }
        return slugs;
    }

    private String imageUrl(String nameRu) {
        return jdbc.queryForObject("select image_url from product where is_demo and name_ru = ?", String.class, nameRu);
    }

    @Test
    void everyPreparedProductGetsItsPictureAndEveryPictureIsAFileOfTheFrontend() throws IOException {
        Map<String, String> slugs = pictureSlugs();
        // 50 prepared at first; D-35 adds a second brand of sour cream
        assertThat(slugs).hasSize(51);
        try {
            loader.applyImages("http://localhost:9000/product-images");
            for (Map.Entry<String, String> entry : slugs.entrySet()) {
                assertThat(imageUrl(entry.getKey())).isEqualTo("http://localhost:9000/product-images/" + entry.getValue() + ".webp");
                assertThat(IMAGES.resolve(entry.getValue() + ".webp")).as("file of %s", entry.getValue()).isRegularFile();
            }
            // the same base again changes nothing; another base (Render: a path of the frontend, trailing slash) moves them all
            assertThat(loader.applyImages("http://localhost:9000/product-images")).isZero();
            assertThat(loader.applyImages("/product-images/")).isEqualTo(51);
            assertThat(imageUrl("Молоко 3,2 % 1 л")).isEqualTo("/product-images/milk.webp");
        } finally {
            jdbc.update("update product set image_url = null where is_demo");
        }
    }

    @Test
    void anEmptyBaseChangesNothing() {
        assertThat(loader.applyImages("")).isZero();
        assertThat(loader.applyImages("  ")).isZero();
        assertThat(loader.applyImages(null)).isZero();
        assertThat(count("select count(*) from product where is_demo and image_url is not null")).isZero();
    }

    @Test
    void anUrlOfAnotherHostIsNeverOverwritten() {
        String operatorUrl = "https://cdn.example.com/photos/milk.jpg";
        try {
            jdbc.update("update product set image_url = ? where is_demo and name_ru = ?", operatorUrl, "Молоко 3,2 % 1 л");
            assertThat(loader.applyImages("/product-images")).isEqualTo(50);
            assertThat(imageUrl("Молоко 3,2 % 1 л")).isEqualTo(operatorUrl);
            assertThat(imageUrl("Молоко 2,5 % 1 л")).isEqualTo("/product-images/milk.webp");
        } finally {
            jdbc.update("update product set image_url = null where is_demo");
        }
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

    @Test
    void everyDemoSupplierHasSyntheticContactsWithOnePreferredAndAnOldBaseGetsThem() {
        assertThat(count("select count(*) from supplier where is_demo and jsonb_array_length(contacts) = 3 "
                + "and contacts @> '[{\"kind\":\"WHATSAPP\",\"preferred\":true}]'::jsonb")).isEqualTo(5);
        assertThat(count("select count(*) from supplier s where is_demo and exists (select 1 from jsonb_array_elements(contacts) c "
                + "where c->>'kind' = 'EMAIL' and c->>'value' not like '%.example')")).isZero();

        jdbc.update("update supplier set contacts = '[]'::jsonb where is_demo and name = 'Мясной двор'");
        assertThat(loader.load()).isZero();
        assertThat(count("select jsonb_array_length(contacts) from supplier where is_demo and name = 'Мясной двор'")).isEqualTo(3);
    }

    // ---------------------------------------------------------------------------------------------- Q-01: coverage

    private static final List<String> DISTRICTS = List.of("Алатауский район", "Алмалинский район", "Ауэзовский район",
            "Бостандыкский район", "Жетысуский район", "Медеуский район", "Наурызбайский район", "Турксибский район");

    @Test
    void everyDistrictIsServedByAtLeastThreeOfTheFiveSuppliers() {
        for (String district : DISTRICTS) {
            int suppliers = count("select count(distinct t.supplier_id) from delivery_zone_terms t join supplier s on s.id = t.supplier_id "
                    + "join delivery_zone z on z.id = t.zone_id where s.is_demo and z.city = 'ALMATY' and z.name_ru = ?", district);
            assertThat(suppliers).as(district).isGreaterThanOrEqualTo(3);
        }
    }

    @Test
    void aBaseMadeBeforeTheCoverageWasWidenedGetsTheMissingZones() {
        UUID supplier = jdbc.queryForObject("select id from supplier where is_demo and name = 'Универсам Опт'", UUID.class);
        UUID zone = jdbc.queryForObject("select id from delivery_zone where city = 'ALMATY' and name_ru = 'Турксибский район'", UUID.class);
        assertThat(jdbc.update("delete from delivery_zone_terms where supplier_id = ? and zone_id = ?", supplier, zone)).isEqualTo(1);

        assertThat(loader.load()).isZero();

        assertThat(count("select count(*) from delivery_zone_terms where supplier_id = ? and zone_id = ?", supplier, zone)).isEqualTo(1);
    }

    /**
     * Q-01, D-33: on the demo base a café in any district can put an offer of each of three common products into its cart
     * and the preview of the checkout has known goods and nothing blocked.
     */
    @Test
    void aCafeInAnyDemoDistrictWithThreeCommonProductsGetsAPreviewWithKnownGoods() throws Exception {
        for (String district : DISTRICTS) {
            TestUser cafe = registerAndLogin("demo-zone");
            UUID org = createOrganization(cafe, "Cafe", "CAFE");
            UUID zone = jdbc.queryForObject("select id from delivery_zone where city = 'ALMATY' and name_ru = ?", UUID.class, district);
            String branch = JsonPath.read(body(cafe.client().post("/api/organizations/" + org + "/branches",
                    Map.of("name", "Филиал", "address", Map.of("city", "ALMATY", "street", "ул. Абая", "building", "10"),
                            "deliveryZoneId", zone)).andExpect(status().isCreated())), "$.id");

            for (String wanted : new String[] {"Молоко 3,2 % 1 л", "Сахар-песок 1 кг", "Масло подсолнечное рафинированное 1 л"}) {
                String found = body(cafe.client().get("/api/organizations/" + org + "/catalog/products?onlyWithOffers=true&q="
                        + wanted).andExpect(status().isOk()));
                List<String> ids = JsonPath.read(found, "$.items[?(@.name=='" + wanted + "')].id");
                assertThat(ids).as(wanted).hasSize(1);
                String offers = body(cafe.client().get("/api/organizations/" + org + "/catalog/products/" + ids.getFirst()
                        + "/offers?branchId=" + branch).andExpect(status().isOk()));
                List<String> usable = JsonPath.read(offers, "$.items[?(@.price.amount != null && @.availability != 'ABSENT')].id");
                assertThat(usable).as(wanted).isNotEmpty();
                cafe.client().send(HttpMethod.PUT, "/api/organizations/" + org + "/cart/lines/" + usable.getFirst() + "?branchId=" + branch,
                        Map.of("quantity", "2")).andExpect(status().isOk());
            }

            String preview = body(cafe.client().post("/api/organizations/" + org + "/cart/checkout-preview?branchId=" + branch, null)
                    .andExpect(status().isOk()));
            assertThat(new java.math.BigDecimal((String) JsonPath.read(preview, "$.plans[0].totals.goodsKnown.amount")))
                    .as(district).isPositive();
            assertThat((List<?>) JsonPath.read(preview, "$.blockedOfferIds")).as(district).isEmpty();
        }
    }
}
