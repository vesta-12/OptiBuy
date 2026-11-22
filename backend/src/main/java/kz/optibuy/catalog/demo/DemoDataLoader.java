package kz.optibuy.catalog.demo;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import kz.optibuy.catalog.service.PriceImports;
import kz.optibuy.catalog.service.PriceImports.ImportRowView;
import kz.optibuy.catalog.service.PriceImports.PriceImportView;

/**
 * The demo base (M-04, profile {@code demo} only; never in the tests' default context and never in production): a small
 * made-up market of Almaty so that the café catalog, the carts and the solver have something to work on.
 * <p>
 * <b>Everything here is invented.</b> The suppliers, the prices, the terms of delivery: none of it is a statement about the
 * real market. Every record carries {@code is_demo} and every source is {@code DEMO}; that is the internal flag by which
 * the data is found and removed before a real pilot. Nothing a viewer sees says so (D-29): names, labels and texts are
 * neutral, and the flag is only in the database and in the API's {@code isDemo}.
 * <p>
 * What it makes: 19 categories (ru/kk; the first six with characteristics), the 8 districts of Almaty as delivery zones, 50 products, a
 * demo operator (a user that nobody can sign in as), 5 suppliers that nobody manages and their terms of delivery. The
 * offers are <em>not</em> inserted: each supplier's price list (a CSV in {@code resources/demo}) goes through the same
 * import as a real one ({@link PriceImports}): read, judged row by row, a price that is missing accepted as «цена по
 * запросу», then published. So the demo also tests the import.
 * <p>
 * Idempotent: it does nothing when demo suppliers exist (found by {@code is_demo} and the fixed id of each supplier, or by
 * the name of a base made before D-29), and an import that was left unfinished is not repeated for a supplier that already
 * has one. A base made before D-29 gets its visible labels renamed in place at the start ({@link #renameLegacyLabels()}). The inserts go in SQL because the owner modules have no write contract for them: this
 * is a seed, not a feature (D-27).
 */
@Component
@Profile("demo")
@Order(DemoDataLoader.ORDER)
public class DemoDataLoader implements ApplicationRunner {

    /** Runs before {@link DemoAccounts} (Q-03). */
    static final int ORDER = 100;

    public static final String OPERATOR_EMAIL = "demo-operator@optibuy.local";
    /** The label every demo record shows as its source: neutral, a viewer cannot tell it from a supplier's own price list. */
    static final String SOURCE_LABEL = "Прайс поставщика";
    /** What bases made before D-29 carry; renamed to {@link #SOURCE_LABEL} at the start. */
    static final String LEGACY_SOURCE_LABEL = "Демо-данные OptiBuy: вымышленный поставщик, цены выдуманы";
    static final String PRODUCT_BRAND = "Ферма Алатау";
    static final String LEGACY_PRODUCT_BRAND = "Демо Ферма";
    static final String OPERATOR_NAME = "Оператор OptiBuy";
    static final String LEGACY_OPERATOR_NAME = "Демо-оператор";
    private static final String LEGACY_NAME_PREFIX = "DEMO · ";

    /** A syntactically valid bcrypt hash of a password that nobody knows: the account cannot be signed in to. */
    private static final String NO_PASSWORD = "{bcrypt}$2a$10$Xq7.DemoOperatorNoSignInXu4k9ZPwB3rYtQeLmN8vCs2HdFgJ1";

    private static final Logger log = LoggerFactory.getLogger(DemoDataLoader.class);

    private static final List<String> DISTRICTS_RU = List.of("Алатауский район", "Алмалинский район", "Ауэзовский район",
            "Бостандыкский район", "Жетысуский район", "Медеуский район", "Наурызбайский район", "Турксибский район");
    private static final List<String> DISTRICTS_KK = List.of("Алатау ауданы", "Алмалы ауданы", "Әуезов ауданы",
            "Бостандық ауданы", "Жетісу ауданы", "Медеу ауданы", "Наурызбай ауданы", "Түрксіб ауданы");

    /** slug, name ru, name kk, characteristics (JSON of {@code category.attribute_defs}). */
    private record DemoCategory(String slug, String ru, String kk, String attributeDefs) {
    }

    private static final List<DemoCategory> CATEGORIES = List.of(
            new DemoCategory("demo-dairy", "Молочная продукция", "Сүт өнімдері", """
                    [{"key":"fat_percent","name":{"ru":"Жирность","kk":"Майлылығы"},"type":"NUMBER","unit":"%",
                      "options":null,"filterable":true,"matchRelevant":true}]"""),
            new DemoCategory("demo-produce", "Овощи и фрукты", "Көкөністер мен жемістер", "[]"),
            new DemoCategory("demo-grocery", "Бакалея", "Бакалея", "[]"),
            new DemoCategory("demo-meat", "Мясо и птица", "Ет және құс еті", "[]"),
            new DemoCategory("demo-oils", "Масла и соусы", "Майлар мен тұздықтар", "[]"),
            new DemoCategory("demo-drinks", "Напитки", "Сусындар", """
                    [{"key":"carbonated","name":{"ru":"Газированный","kk":"Газдалған"},"type":"BOOLEAN","unit":null,
                      "options":null,"filterable":true,"matchRelevant":false}]"""),
            // D-32: thirteen more, so that a supplier finds a category for most of what a café buys. The Kazakh names are a draft (D-28).
            new DemoCategory("demo-cheese", "Сыры", "Ірімшіктер", "[]"),
            new DemoCategory("demo-eggs", "Яйца", "Жұмыртқа", "[]"),
            new DemoCategory("demo-seafood", "Рыба и морепродукты", "Балық және теңіз өнімдері", "[]"),
            new DemoCategory("demo-deli", "Колбасы и деликатесы", "Шұжықтар мен деликатестер", "[]"),
            new DemoCategory("demo-greens", "Зелень", "Жасыл көкөністер", "[]"),
            new DemoCategory("demo-bakery", "Хлеб и выпечка", "Нан және наубайхана өнімдері", "[]"),
            new DemoCategory("demo-confectionery", "Кондитерские изделия", "Кондитерлік өнімдер", "[]"),
            new DemoCategory("demo-spices", "Специи и приправы", "Дәмдеуіштер мен татымдықтар", "[]"),
            new DemoCategory("demo-canned", "Консервы", "Консервілер", "[]"),
            new DemoCategory("demo-frozen", "Замороженные продукты", "Мұздатылған өнімдер", "[]"),
            new DemoCategory("demo-coffee-tea", "Кофе и чай", "Кофе және шай", "[]"),
            new DemoCategory("demo-packaging", "Упаковка и одноразовая посуда", "Қаптама және бір рет қолданылатын ыдыс", "[]"),
            new DemoCategory("demo-household", "Хозтовары и химия", "Шаруашылық тауарлары және химия", "[]"));

    /**
     * One zone of a supplier: the kind of cost ({@code FIXED}, {@code FREE_FROM}, {@code BY_AGREEMENT}, {@code UNKNOWN}), the
     * amounts, the days and the time to order by. A district that a supplier has no zone for is not served.
     */
    private record ZoneTerms(int district, String kind, Integer cost, Integer threshold, Integer otherwise, Integer leadDays,
            String days, String cutoff) {
    }

    /** {@code minimumKind}: {@code NONE}, {@code AMOUNT} or {@code UNKNOWN}. */
    private record DemoSupplier(UUID id, String name, String legalName, String descriptionRu, String descriptionKk, List<String> categories,
            String csv, String minimumKind, Integer minimumAmount, String minimumIncludesDelivery, String notesRu,
            String notesKk, List<ZoneTerms> zones) {
    }

    private static List<ZoneTerms> everywhere(String kind, Integer cost, Integer threshold, Integer otherwise, Integer lead,
            String days, String cutoff, int... districts) {
        List<ZoneTerms> zones = new ArrayList<>();
        for (int district : districts) {
            zones.add(new ZoneTerms(district, kind, cost, threshold, otherwise, lead, days, cutoff));
        }
        return zones;
    }

    /** The stable id of the n-th demo supplier: a marker that no viewer sees. */
    private static UUID supplierId(int n) {
        return new UUID(0x0D29_0000_0000_4000L, 0x8000_0000_0000_0000L | n);
    }

    private static final List<DemoSupplier> SUPPLIERS = List.of(
            // a fixed fee everywhere, a minimum order of a known amount
            new DemoSupplier(supplierId(1), "Фреш Маркет", "ТОО «Фреш Маркет»",
                    "Молочные продукты, овощи и зелень.",
                    "Сүт өнімдері, көкөністер мен жасыл өнімдер.",
                    List.of("demo-dairy", "demo-produce"), "fresh-market.csv", "AMOUNT", 15000, "NO",
                    "Заказ до 16:00 — доставка на следующий день.",
                    "Сағат 16:00-ге дейін тапсырыс берсеңіз, келесі күні жеткізеді.",
                    everywhere("FIXED", 2500, null, null, 1, "{MON,TUE,WED,THU,FRI,SAT}", "16:00", 0, 1, 2, 3, 4, 5, 6, 7)),
            // free from a threshold, one district is not served, no minimum order
            new DemoSupplier(supplierId(2), "ОптТорг Алматы", "ТОО «ОптТорг Алматы»",
                    "Бакалея, масла и соусы оптом.",
                    "Көтерме бакалея, майлар мен тұздықтар.",
                    List.of("demo-grocery", "demo-oils", "demo-drinks"), "opt-torg.csv", "NONE", null, "UNKNOWN",
                    "Бесплатно от суммы заказа, ниже — платная доставка.",
                    "Тапсырыс сомасынан бастап тегін, одан төмен — ақылы жеткізу.",
                    everywhere("FREE_FROM", null, 30000, 3000, 2, "{TUE,THU,SAT}", "15:00", 0, 1, 2, 3, 5, 6, 7)),
            // delivery by agreement, the minimum order is not known; the price lists are in small packs (ml and g)
            new DemoSupplier(supplierId(3), "Гастро Сервис", "ТОО «Гастро Сервис»",
                    "Соусы, масла и напитки в малой фасовке.",
                    "Шағын қаптамадағы тұздықтар, майлар және сусындар.",
                    List.of("demo-oils", "demo-drinks", "demo-dairy", "demo-grocery"), "gastro-service.csv", "UNKNOWN", null,
                    "UNKNOWN", "Условия доставки согласуются с менеджером.",
                    "Жеткізу шарттары менеджермен келісіледі.",
                    everywhere("BY_AGREEMENT", null, null, null, null, null, null, 1, 2, 3, 4, 5, 6)),
            // delivery cost not known, a big minimum order
            new DemoSupplier(supplierId(4), "Мясной двор", "ИП «Мясной двор»",
                    "Мясо, птица и яйца.",
                    "Ет, құс еті және жұмыртқа.",
                    List.of("demo-meat", "demo-dairy"), "meat-yard.csv", "AMOUNT", 50000, "YES",
                    "Стоимость доставки не указана поставщиком.",
                    "Жеткізу құнын жеткізуші көрсетпеген.",
                    everywhere("UNKNOWN", null, null, null, 1, null, null, 0, 1, 2, 3, 4, 5, 6, 7)),
            // a fixed fee in four districts, free from a threshold in four
            new DemoSupplier(supplierId(5), "Универсам Опт", "ТОО «Универсам Опт»",
                    "Широкий ассортимент для кафе.",
                    "Кафелерге арналған кең ассортимент.",
                    List.of("demo-dairy", "demo-produce", "demo-grocery", "demo-meat", "demo-oils", "demo-drinks"),
                    "universam-opt.csv", "AMOUNT", 20000, "NO", "Доставка ежедневно.",
                    "Күн сайын жеткізеді.",
                    concat(everywhere("FIXED", 1500, null, null, 0, "{MON,TUE,WED,THU,FRI,SAT,SUN}", "12:00", 1, 2, 3, 5),
                            everywhere("FREE_FROM", null, 40000, 4000, 1, "{MON,WED,FRI}", "18:00", 0, 4, 6, 7))));

    /**
     * D-37: the invented address of a demo supplier: a real major street, an invented building, a point inside Almaty. Synthetic
     * like the rest of the demo data (D-29: nothing in the interface says so).
     */
    private record DemoAddress(String street, String building, String unit, String comment, String lat, String lng) {
    }

    private static final Map<String, DemoAddress> ADDRESSES = Map.of(
            "Фреш Маркет", new DemoAddress("ул. Розыбакиева", "247", null, "Склад, ворота со двора", "43.212500", "76.889000"),
            "ОптТорг Алматы", new DemoAddress("пр. Райымбека", "212", "5", "Вход со стороны парковки", "43.269000", "76.947000"),
            "Гастро Сервис", new DemoAddress("пр. Аль-Фараби", "77", "12", null, "43.218000", "76.928000"),
            "Мясной двор", new DemoAddress("ул. Тимирязева", "42", null, "Холодильный склад, второй въезд", "43.233000", "76.905000"),
            "Универсам Опт", new DemoAddress("ул. Толе би", "286", "3", "Центральный склад", "43.242000", "76.901000"));

    private static List<ZoneTerms> concat(List<ZoneTerms> first, List<ZoneTerms> second) {
        List<ZoneTerms> all = new ArrayList<>(first);
        all.addAll(second);
        return all;
    }

    private final NamedParameterJdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final PriceImports imports;
    private final String imageBaseUrl;

    DemoDataLoader(NamedParameterJdbcTemplate jdbc, PlatformTransactionManager transactionManager, PriceImports imports,
            @Value("${optibuy.demo.image-base-url:}") String imageBaseUrl) {
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(transactionManager);
        this.imports = imports;
        this.imageBaseUrl = imageBaseUrl == null ? "" : imageBaseUrl.strip();
    }

    @Override
    public void run(ApplicationArguments args) {
        load();
    }

    /**
     * Makes the demo base if it is not there; finishes the price lists that were not imported yet.
     *
     * @return how many price lists this call imported (0 when the base was complete already)
     */
    public int load() {
        renameLegacyLabels();
        UUID operator = ensureBase();
        topUpProducts();
        topUpZoneCoverage();
        applyImages(imageBaseUrl);
        int imported = 0;
        for (UUID supplierId : jdbc.queryForList("select id from supplier where is_demo order by name", Map.<String, Object>of(), UUID.class)) {
            String name = jdbc.queryForObject("select name from supplier where id = :id", Map.of("id", supplierId), String.class);
            boolean has = Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from price_import where supplier_id = :id)",
                    Map.of("id", supplierId), Boolean.class));
            DemoSupplier demo = SUPPLIERS.stream().filter(candidate -> candidate.name().equals(name)).findFirst().orElse(null);
            if (!has && demo != null) {
                importPriceList(operator, supplierId, demo);
                imported++;
            }
        }
        topUpOffers();
        confirmAvailability();
        markSoldByWeight();
        if (imported > 0) {
            log.info("Demo data loaded: {} price lists imported. All of it is made up.", imported);
        }
        return imported;
    }

    /** An offer added after the price lists: supplier (by name), article, product (by name), pack, price per pack. */
    private record ExtraOffer(String supplier, String sku, String product, String brand, String packKind, int inner, String content, String unit,
            String label, int price) {
    }

    /**
     * Q-04: the offers that a typical café basket needs and the price lists lack (olive oil was sold only by the supplier
     * whose delivery is by agreement). They are inserted in SQL for the same reason as the base is, and an article that exists is
     * not touched, so this does nothing on a base that has them.
     */
    private static final List<ExtraOffer> EXTRA_OFFERS = List.of(
            new ExtraOffer("Универсам Опт", "UO-101", "Масло оливковое 500 мл", null, "BOX", 12, "500", "ML", "короб 12 x 500 мл", 36000),
            new ExtraOffer("ОптТорг Алматы", "OT-101", "Масло оливковое 500 мл", null, "BOX", 20, "500", "ML", "короб 20 x 500 мл", 58000),
            // D-35: the same milk in two pack sizes (12 and 6 litres a box) at two suppliers, to show the choice of a pack and an extra volume
            new ExtraOffer("ОптТорг Алматы", "OT-102", "Молоко 3,2 % 1 л", "Ферма Алатау", "BOX", 6, "1", "L", "короб 6 x 1 л", 5200),
            // D-35: sour cream of a second brand (similar products, "alternatives" of the optimizer), different packs and prices
            new ExtraOffer("Универсам Опт", "UO-102", "Сметана 20 % 350 г", "Зелёный луг", "BOX", 10, "350", "G", "короб 10 x 350 г", 8200),
            new ExtraOffer("ОптТорг Алматы", "OT-103", "Сметана 20 % 350 г", "Зелёный луг", "BOX", 12, "350", "G", "короб 12 x 350 г", 9300),
            new ExtraOffer("Фреш Маркет", "FM-101", "Сметана 20 % 350 г", "Зелёный луг", "BOX", 20, "350", "G", "ящик 20 x 350 г", 15800));

    private void topUpOffers() {
        transaction.executeWithoutResult(status -> {
            Timestamp now = Timestamp.from(Instant.now());
            for (ExtraOffer offer : EXTRA_OFFERS) {
                int inserted = jdbc.update("""
                        insert into offer (id, supplier_id, product_id, category_id, title, sku, attributes, match_status, match_review,
                            pack_kind, pack_inner_count, pack_content_value, pack_content_unit, pack_label, price_amount, price_currency,
                            price_per, price_status, price_updated_at, availability, availability_updated_at, status, visibility,
                            source_kind, source_label, price_import_id, is_demo, created_at, updated_at, version)
                        select :id, s.id, p.id, p.category_id, p.name_ru, :sku, '[]'::jsonb, 'EXACT', 'CONFIRMED',
                            :packKind, :inner, cast(:content as numeric), :unit, :label, :price, 'KZT', 'PACK',
                            'CONFIRMED_BY_SUPPLIER', :now, 'CONFIRMED', :now, 'PUBLISHED', 'PUBLIC', 'DEMO',
                            :sourceLabel, (select i.id from price_import i where i.supplier_id = s.id order by i.created_at limit 1),
                            true, :now, :now, 0
                        from supplier s, product p
                        where s.is_demo and s.name = :supplier and p.is_demo and not p.archived and p.name_ru = :product
                            and p.brand is not distinct from cast(:brand as varchar)
                            and not exists (select 1 from offer where supplier_id = s.id and sku = :sku)""",
                        new MapSqlParameterSource("id", UUID.randomUUID()).addValue("sku", offer.sku()).addValue("packKind", offer.packKind())
                                .addValue("inner", offer.inner()).addValue("content", offer.content()).addValue("unit", offer.unit())
                                .addValue("label", offer.label()).addValue("price", offer.price()).addValue("now", now)
                                .addValue("sourceLabel", SOURCE_LABEL).addValue("supplier", offer.supplier())
                                .addValue("product", offer.product()).addValue("brand", offer.brand()));
                if (inserted > 0) {
                    log.info("Demo data: {} now offers {}", offer.supplier(), offer.product());
                }
            }
        });
    }

    /**
     * D-35: the products of {@code products.csv} that a base made earlier lacks (a second brand of sour cream, for the
     * similar products), by name and brand. A fresh base has them all already, so this does nothing there.
     */
    private void topUpProducts() {
        transaction.executeWithoutResult(status -> {
            Timestamp now = Timestamp.from(Instant.now());
            for (String line : resource("products.csv").lines().skip(1).filter(row -> !row.isBlank()).toList()) {
                String[] cells = line.split(";", -1);
                int inserted = jdbc.update("""
                        insert into product (id, category_id, name_ru, name_kk, brand, base_unit, attributes, review_status, is_demo,
                            archived, created_at, updated_at, version)
                        select :id, c.id, :ru, :kk, :brand, :unit, cast(:attributes as jsonb), 'VERIFIED', true, false, :now, :now, 0
                        from category c
                        where c.slug = :category
                            and not exists (select 1 from product where is_demo and name_ru = :ru
                                and brand is not distinct from cast(:brand as varchar))""",
                        new MapSqlParameterSource("id", UUID.randomUUID()).addValue("category", cells[0])
                                .addValue("ru", cells[1]).addValue("kk", blankToNull(cells[2])).addValue("brand", blankToNull(cells[3]))
                                .addValue("unit", cells[4]).addValue("attributes", attributesJson(cells[5])).addValue("now", now));
                if (inserted > 0) {
                    log.info("Demo data: product {} added", cells[1]);
                }
            }
        });
    }

    /** The suppliers whose price lists say nothing about availability, and whose offers a café should be able to count on. */
    private static final List<String> STOCKED_SUPPLIERS = List.of("Фреш Маркет", "ОптТорг Алматы", "Универсам Опт");

    /**
     * Q-04: the offers of the three suppliers with known delivery and minimum order that were imported without a stock figure
     * get «в наличии», so that a usual basket has a confirmed total. An offer that someone has edited (it has an availability
     * date) or whose price is «по запросу» is left alone; the other two suppliers stay unknown on purpose, to show what an
     * unconfirmed total looks like.
     */
    private void confirmAvailability() {
        transaction.executeWithoutResult(status -> {
            int confirmed = jdbc.update("""
                    update offer set availability = 'CONFIRMED', availability_updated_at = price_updated_at
                    where is_demo and availability = 'UNKNOWN' and availability_updated_at is null and price_amount is not null
                        and price_updated_at is not null and supplier_id in (select id from supplier where is_demo and name in (:names))""",
                    Map.of("names", STOCKED_SUPPLIERS));
            if (confirmed > 0) {
                log.info("Demo data: availability confirmed on {} offers", confirmed);
            }
        });
    }

    /**
     * D-33: vegetables, fruit and meat are sold by weight (step 0.5 kg, minimum 1 kg). A price per bag or box is first turned
     * into a price per kg (the bag of 30 kg at 5 700 is 190 per kg), because a café counts kilograms here. Only demo offers
     * of the two categories; run again it changes nothing.
     */
    private void markSoldByWeight() {
        transaction.executeWithoutResult(status -> {
            String demoWeighed = """
                    from offer o left join product p on p.id = o.product_id
                    where o.is_demo and not o.sold_by_weight and o.pack_content_unit = 'KG'
                        and coalesce(o.category_id, p.category_id) in (select id from category where slug in ('demo-produce', 'demo-meat'))""";
            jdbc.update("""
                    update offer set price_amount = round(price_amount / (pack_inner_count * pack_content_value), 2), price_per = 'KG'
                    where id in (select o.id """ + " " + demoWeighed + " " + """
                        and o.price_per = 'PACK')""", Map.<String, Object>of());
            int marked = jdbc.update("""
                    update offer set sold_by_weight = true, weight_step = 0.5, weight_min = 1
                    where id in (select o.id """ + " " + demoWeighed + " " + """
                        and o.price_per = 'KG')""", Map.<String, Object>of());
            if (marked > 0) {
                log.info("Demo data: {} offers are sold by weight", marked);
            }
        });
    }

    // ------------------------------------------------------------------------------------------------- the base

    /** Everything except the offers, in one transaction; the id of the demo operator. */
    private UUID ensureBase() {
        return transaction.execute(status -> {
            UUID operator = ensureOperator();
            boolean exists = Boolean.TRUE.equals(jdbc.queryForObject(
                    "select exists(select 1 from supplier where is_demo and (id in (:ids) or name in (:names)))",
                    Map.of("ids", SUPPLIERS.stream().map(DemoSupplier::id).toList(),
                            "names", SUPPLIERS.stream().map(DemoSupplier::name).toList()), Boolean.class));
            // every start: a base made before D-32 gets the new categories too (nothing is inserted twice: slug is unique)
            Map<String, UUID> categories = insertCategories(Instant.now());
            if (!exists) {
                Instant now = Instant.now();
                List<UUID> zones = insertZones(now);
                insertProducts(categories, now);
                for (DemoSupplier supplier : SUPPLIERS) {
                    insertSupplier(supplier, categories, zones, now);
                }
            }
            ensureAddresses();
            return operator;
        });
    }

    /** Every start: a base made before D-37 gets the addresses too; an address that exists is left alone. */
    private void ensureAddresses() {
        for (Map.Entry<String, DemoAddress> entry : ADDRESSES.entrySet()) {
            DemoAddress address = entry.getValue();
            jdbc.update("""
                    update supplier set address_city = 'ALMATY', address_street = :street, address_building = :building,
                        address_unit = :unit, address_comment = :comment, address_lat = cast(:lat as numeric),
                        address_lng = cast(:lng as numeric)
                    where is_demo and organization_id is null and name = :name and address_street is null""",
                    new MapSqlParameterSource("name", entry.getKey()).addValue("street", address.street())
                            .addValue("building", address.building()).addValue("unit", address.unit())
                            .addValue("comment", address.comment()).addValue("lat", address.lat()).addValue("lng", address.lng()));
        }
    }

    private UUID ensureOperator() {
        Instant now = Instant.now();
        jdbc.update("""
                insert into user_account (id, email, password_hash, display_name, created_at, updated_at, version)
                values (:id, :email, :hash, :name, :now, :now, 0) on conflict (email) do nothing""",
                new MapSqlParameterSource("id", UUID.randomUUID()).addValue("email", OPERATOR_EMAIL).addValue("hash", NO_PASSWORD)
                        .addValue("name", OPERATOR_NAME)
                        .addValue("now", Timestamp.from(now)));
        UUID id = jdbc.queryForObject("select id from user_account where email = :email", Map.of("email", OPERATOR_EMAIL), UUID.class);
        jdbc.update("insert into staff_member (user_id, role, created_at) values (:id, 'OPERATOR', :now) on conflict (user_id) do nothing",
                new MapSqlParameterSource("id", id).addValue("now", Timestamp.from(now)));
        return id;
    }

    private Map<String, UUID> insertCategories(Instant now) {
        Map<String, UUID> ids = new LinkedHashMap<>();
        int order = 100;
        for (DemoCategory category : CATEGORIES) {
            jdbc.update("""
                    insert into category (id, slug, name_ru, name_kk, sort_order, attribute_defs, created_at, updated_at, version)
                    values (:id, :slug, :ru, :kk, :order, cast(:defs as jsonb), :now, :now, 0) on conflict (slug) do nothing""",
                    new MapSqlParameterSource("id", UUID.randomUUID()).addValue("slug", category.slug()).addValue("ru", category.ru())
                            .addValue("kk", category.kk()).addValue("order", order++).addValue("defs", category.attributeDefs())
                            .addValue("now", Timestamp.from(now)));
            ids.put(category.slug(), jdbc.queryForObject("select id from category where slug = :slug",
                    Map.of("slug", category.slug()), UUID.class));
        }
        return ids;
    }

    private List<UUID> insertZones(Instant now) {
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < DISTRICTS_RU.size(); i++) {
            jdbc.update("""
                    insert into delivery_zone (id, city, name_ru, name_kk, sort_order, created_at, updated_at, version)
                    values (:id, 'ALMATY', :ru, :kk, :order, :now, :now, 0) on conflict (city, name_ru) do nothing""",
                    new MapSqlParameterSource("id", UUID.randomUUID()).addValue("ru", DISTRICTS_RU.get(i))
                            .addValue("kk", DISTRICTS_KK.get(i)).addValue("order", 100 + i).addValue("now", Timestamp.from(now)));
            ids.add(jdbc.queryForObject("select id from delivery_zone where city = 'ALMATY' and name_ru = :ru",
                    Map.of("ru", DISTRICTS_RU.get(i)), UUID.class));
        }
        return ids;
    }

    /** {@code products.csv}: category slug; Russian name; Kazakh name; brand; base unit; characteristics as {@code key=value;…}; picture slug (see {@link #applyImages}). */
    private void insertProducts(Map<String, UUID> categories, Instant now) {
        List<String> lines = resource("products.csv").lines().skip(1).filter(line -> !line.isBlank()).toList();
        for (String line : lines) {
            String[] cells = line.split(";", -1);
            jdbc.update("""
                    insert into product (id, category_id, name_ru, name_kk, brand, base_unit, attributes, review_status, is_demo,
                        archived, created_at, updated_at, version)
                    values (:id, :category, :ru, :kk, :brand, :unit, cast(:attributes as jsonb), 'VERIFIED', true, false, :now, :now, 0)""",
                    new MapSqlParameterSource("id", UUID.randomUUID()).addValue("category", categories.get(cells[0]))
                            .addValue("ru", cells[1]).addValue("kk", blankToNull(cells[2])).addValue("brand", blankToNull(cells[3]))
                            .addValue("unit", cells[4]).addValue("attributes", attributesJson(cells[5]))
                            .addValue("now", Timestamp.from(now)));
        }
    }

    /** The folder (a bucket in MinIO, a folder of the frontend's {@code public/}) that holds the pictures: part of every URL made here. */
    static final String IMAGE_FOLDER = "product-images";

    /**
     * Product pictures (D-30, local test and presentation only): sets {@code product.image_url} of every demo product to
     * {@code <base>/<slug>.webp}, the slug being the last column of {@code products.csv}. It also moves a base made earlier:
     * a product whose URL is empty or already ends in {@code /product-images/<slug>.webp} (the URL of an older base) gets the
     * new one; any other URL (an operator's, on another host) is never overwritten. An empty base changes nothing.
     *
     * @param baseUrl the address the browser loads the pictures from, without the file name (an absolute URL of MinIO or a
     *                path of the frontend such as {@code /product-images}); empty = leave {@code image_url} as it is
     * @return how many products were changed
     */
    public int applyImages(String baseUrl) {
        String base = baseUrl == null ? "" : baseUrl.strip();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        if (base.isEmpty()) {
            return 0;
        }
        int changed = 0;
        for (String line : resource("products.csv").lines().skip(1).filter(row -> !row.isBlank()).toList()) {
            String[] cells = line.split(";", -1);
            if (cells.length < 7 || cells[6].isBlank()) {
                continue;
            }
            String slug = cells[6].strip();
            changed += jdbc.update("""
                    update product set image_url = :url, updated_at = :now
                    where is_demo and name_ru = :ru and image_url is distinct from :url
                        and (image_url is null or image_url like :older)""",
                    new MapSqlParameterSource("url", base + "/" + slug + ".webp").addValue("ru", cells[1])
                            .addValue("older", "%/" + IMAGE_FOLDER + "/" + slug + ".webp")
                            .addValue("now", Timestamp.from(Instant.now())));
        }
        if (changed > 0) {
            log.info("Demo data: {} product pictures point to {}", changed, base);
        }
        return changed;
    }

    private static String attributesJson(String text) {
        if (text.isBlank()) {
            return "[]";
        }
        List<String> items = new ArrayList<>();
        for (String pair : text.split(";")) {
            String[] keyValue = pair.split("=", 2);
            items.add("{\"key\":\"" + keyValue[0] + "\",\"value\":\"" + keyValue[1] + "\"}");
        }
        return "[" + String.join(",", items) + "]";
    }

    private void insertSupplier(DemoSupplier supplier, Map<String, UUID> categories, List<UUID> zones, Instant now) {
        UUID id = supplier.id();
        Timestamp stamp = Timestamp.from(now);
        jdbc.update("""
                insert into supplier (id, name, legal_name, description_ru, description_kk, verification_status, published_at,
                    source_kind, source_label, is_demo, contacts, created_at, updated_at, version)
                values (:id, :name, :legal, :ru, :kk, 'VERIFIED', :now, 'DEMO', :label, true, cast(:contacts as jsonb), :now, :now, 0)""",
                new MapSqlParameterSource("id", id).addValue("name", supplier.name()).addValue("legal", supplier.legalName())
                        .addValue("ru", supplier.descriptionRu()).addValue("kk", supplier.descriptionKk())
                        .addValue("label", SOURCE_LABEL).addValue("now", stamp)
                        .addValue("contacts", contactsJson(SUPPLIERS.indexOf(supplier) + 1)));
        for (String slug : supplier.categories()) {
            jdbc.update("insert into supplier_category (supplier_id, category_id) values (:supplier, :category)",
                    Map.of("supplier", id, "category", categories.get(slug)));
        }
        jdbc.update("""
                insert into delivery_terms (supplier_id, min_order_kind, min_order_amount, min_order_currency,
                    min_order_includes_delivery, notes_ru, notes_kk, source_kind, source_label, created_at, updated_at, version)
                values (:id, :kind, :amount, :currency, :includes, :ru, :kk, 'DEMO', :label, :now, :now, 0)""",
                new MapSqlParameterSource("id", id).addValue("kind", supplier.minimumKind())
                        .addValue("amount", supplier.minimumAmount()).addValue("currency", supplier.minimumAmount() == null ? null : "KZT")
                        .addValue("includes", supplier.minimumIncludesDelivery()).addValue("ru", supplier.notesRu())
                        .addValue("kk", supplier.notesKk()).addValue("label", SOURCE_LABEL).addValue("now", stamp));
        for (ZoneTerms zone : supplier.zones()) {
            insertZoneTerms(id, zones.get(zone.district()), zone);
        }
    }

    /** Channels on the example domain and numbers of the form +7700000000N: they show the request links and reach nobody. */
    private static String contactsJson(int n) {
        return "[{\"kind\":\"WHATSAPP\",\"value\":\"+7700000000" + n + "\",\"label\":\"WhatsApp\",\"preferred\":true},"
                + "{\"kind\":\"EMAIL\",\"value\":\"orders@supplier-" + n + ".example\",\"label\":\"Почта\",\"preferred\":false},"
                + "{\"kind\":\"TELEGRAM\",\"value\":\"@supplier_orders_" + n + "\",\"label\":\"Telegram\",\"preferred\":false}]";
    }

    private void insertZoneTerms(UUID supplierId, UUID zoneId, ZoneTerms zone) {
        boolean money = zone.cost() != null || zone.threshold() != null;
        jdbc.update("""
                insert into delivery_zone_terms (id, supplier_id, zone_id, cost_kind, cost_amount, threshold_amount,
                    otherwise_amount, currency, lead_time_days, delivery_days, cutoff_time)
                values (:id, :supplier, :zone, :kind, :cost, :threshold, :otherwise, :currency, :lead,
                    cast(:days as varchar(3)[]), cast(:cutoff as time))""",
                new MapSqlParameterSource("id", UUID.randomUUID()).addValue("supplier", supplierId).addValue("zone", zoneId)
                        .addValue("kind", zone.kind()).addValue("cost", zone.cost()).addValue("threshold", zone.threshold())
                        .addValue("otherwise", zone.otherwise()).addValue("currency", money ? "KZT" : null)
                        .addValue("lead", zone.leadDays()).addValue("days", zone.days()).addValue("cutoff", zone.cutoff()));
    }

    /**
     * D-29: a base made before the data stopped saying what it is gets its visible texts renamed in place: «DEMO · …»
     * suppliers, the «(демо)» legal names, the notes, the source labels, the brand, the operator's name and the contacts' labels.
     * Each step is guarded by what the old text was, so a text that someone edited is never overwritten, and a base that is
     * already renamed is not touched (idempotent). {@code is_demo} and {@code source_kind = 'DEMO'} stay: they are how the data is found.
     */
    private void renameLegacyLabels() {
        transaction.executeWithoutResult(status -> {
            for (DemoSupplier demo : SUPPLIERS) {
                String legacyName = LEGACY_NAME_PREFIX + demo.name();
                MapSqlParameterSource params = new MapSqlParameterSource("old", legacyName).addValue("name", demo.name())
                        .addValue("legal", demo.legalName()).addValue("ru", demo.descriptionRu()).addValue("kk", demo.descriptionKk())
                        .addValue("notesRu", demo.notesRu()).addValue("notesKk", demo.notesKk())
                        .addValue("legacyNotesRu", demo.notesRu() + " Демо-условия.").addValue("legacyNotesKk", demo.notesKk() + " Демо шарттар.")
                        .addValue("label", SOURCE_LABEL).addValue("legacyLabel", LEGACY_SOURCE_LABEL);
                jdbc.update("""
                        update supplier set name = :name, legal_name = :legal, description_ru = :ru, description_kk = :kk
                        where is_demo and name = :old""", params);
                jdbc.update("""
                        update delivery_terms set notes_ru = :notesRu where notes_ru = :legacyNotesRu
                            and supplier_id in (select id from supplier where is_demo and name = :name)""", params);
                jdbc.update("""
                        update delivery_terms set notes_kk = :notesKk where notes_kk = :legacyNotesKk
                            and supplier_id in (select id from supplier where is_demo and name = :name)""", params);
            }
            jdbc.update("update supplier set source_label = :label where is_demo and source_label = :legacy",
                    Map.of("label", SOURCE_LABEL, "legacy", LEGACY_SOURCE_LABEL));
            jdbc.update("update delivery_terms set source_label = :label where source_label = :legacy",
                    Map.of("label", SOURCE_LABEL, "legacy", LEGACY_SOURCE_LABEL));
            jdbc.update("update offer set source_label = :label where is_demo and source_label = :legacy",
                    Map.of("label", SOURCE_LABEL, "legacy", LEGACY_SOURCE_LABEL));
            jdbc.update("update product set brand = :brand where is_demo and brand = :legacy",
                    Map.of("brand", PRODUCT_BRAND, "legacy", LEGACY_PRODUCT_BRAND));
            jdbc.update("update user_account set display_name = :name where email = :email and display_name = :legacy",
                    Map.of("name", OPERATOR_NAME, "email", OPERATOR_EMAIL, "legacy", LEGACY_OPERATOR_NAME));
            // the contacts of a demo supplier that still carry the old «(демо)» labels are written again with the neutral ones
            for (DemoSupplier demo : SUPPLIERS) {
                jdbc.update("""
                        update supplier set contacts = cast(:contacts as jsonb)
                        where is_demo and name = :name and (contacts::text like '%(демо)%' or contacts::text like '%demo%')""",
                        Map.of("contacts", contactsJson(SUPPLIERS.indexOf(demo) + 1), "name", demo.name()));
            }
        });
    }

    /**
     * Q-01: a base made before the coverage was widened (at least 3 of the 5 suppliers serve every district) gets the zones
     * it lacks. A zone a supplier already has a row for is never touched, so this does nothing on a base that is complete.
     */
    private void topUpZoneCoverage() {
        transaction.executeWithoutResult(status -> {
            Map<Integer, UUID> zones = new LinkedHashMap<>();
            for (int i = 0; i < DISTRICTS_RU.size(); i++) {
                List<UUID> found = jdbc.queryForList("select id from delivery_zone where city = 'ALMATY' and name_ru = :ru",
                        Map.of("ru", DISTRICTS_RU.get(i)), UUID.class);
                if (!found.isEmpty()) {
                    zones.put(i, found.getFirst());
                }
            }
            for (DemoSupplier demo : SUPPLIERS) {
                // a base made before the demo had contacts gets them; contacts that someone filled in are left alone
                jdbc.update("update supplier set contacts = cast(:contacts as jsonb) where is_demo and name = :name and contacts = '[]'::jsonb",
                        Map.of("contacts", contactsJson(SUPPLIERS.indexOf(demo) + 1), "name", demo.name()));
                List<UUID> ids = jdbc.queryForList("select id from supplier where is_demo and name = :name",
                        Map.of("name", demo.name()), UUID.class);
                if (ids.isEmpty()) {
                    continue;
                }
                for (ZoneTerms zone : demo.zones()) {
                    UUID zoneId = zones.get(zone.district());
                    boolean has = zoneId == null || Boolean.TRUE.equals(jdbc.queryForObject(
                            "select exists(select 1 from delivery_zone_terms where supplier_id = :supplier and zone_id = :zone)",
                            Map.of("supplier", ids.getFirst(), "zone", zoneId), Boolean.class));
                    if (!has) {
                        insertZoneTerms(ids.getFirst(), zoneId, zone);
                        log.info("Demo data: {} now serves {}", demo.name(), DISTRICTS_RU.get(zone.district()));
                    }
                }
            }
        });
    }

    // ------------------------------------------------------------------------------------------------- the offers

    /**
     * The same way a real price list goes: upload, review, publish. A row with no price is accepted as «цена по запросу»
     * (the rows that are only warnings are acknowledged too); a row that is still an error is not published, so a mistake in a
     * demo file shows up as fewer offers, never as a wrong one.
     */
    private void importPriceList(UUID operator, UUID supplierId, DemoSupplier supplier) {
        byte[] content = bytes(supplier.csv());
        PriceImportView uploaded = imports.upload(operator, supplierId, supplier.csv(), content, Locale.forLanguageTag("ru"));
        if (!"READY_FOR_REVIEW".equals(uploaded.status())) {
            log.warn("Demo price list {} was not read: {} {}", supplier.csv(), uploaded.status(),
                    uploaded.failure() == null ? "" : uploaded.failure().code());
            return;
        }
        List<UUID> rowIds = new ArrayList<>();
        for (int page = 0;; page++) {
            var rows = imports.rows(operator, supplierId, uploaded.id(), List.of(), null, PageRequest.of(page, 100), Locale.forLanguageTag("ru"));
            rows.getContent().stream().map(ImportRowView::id).forEach(rowIds::add);
            if (!rows.hasNext()) {
                break;
            }
        }
        for (int from = 0; from < rowIds.size(); from += PriceImports.MAX_BULK) {
            imports.changeRows(operator, supplierId, uploaded.id(),
                    rowIds.subList(from, Math.min(rowIds.size(), from + PriceImports.MAX_BULK)), "ACKNOWLEDGE");
        }
        PriceImportView reviewed = imports.get(operator, supplierId, uploaded.id());
        imports.publish(operator, supplierId, uploaded.id(), reviewed.version());
    }

    private static byte[] bytes(String name) {
        try (InputStream in = new ClassPathResource("demo/" + name).getInputStream()) {
            return in.readAllBytes();
        } catch (IOException missing) {
            throw new IllegalStateException("The demo file demo/" + name + " is missing", missing);
        }
    }

    private static String resource(String name) {
        return new String(bytes(name), StandardCharsets.UTF_8);
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text;
    }
}
