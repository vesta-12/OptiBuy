package kz.optibuy.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.SQLException;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * {@code V007__core_domain.sql} on real PostgreSQL 18: it applies on top of a database with data, and the database
 * itself keeps the product invariants that must never depend on one service being right (an unknown price is not 0,
 * a need is not a pack, extra volume only with consent, a change of terms keeps what was).
 */
class CoreDomainMigrationTests {

    private static final String CHECK = "23514";
    private static final String UNIQUE = "23505";
    private static final String FOREIGN_KEY = "23503";

    private static final String USER = "00000000-0000-0000-0000-00000000000a";
    private static final String CAFE = "00000000-0000-0000-0000-0000000000c1";
    private static final String SUPPLIER_ORG = "00000000-0000-0000-0000-0000000000c2";
    private static final String ZONE = "00000000-0000-0000-0000-0000000000d1";
    private static final String CATEGORY = "00000000-0000-0000-0000-0000000000e1";
    private static final String SUPPLIER = "00000000-0000-0000-0000-0000000000f1";
    private static final String PRODUCT = "00000000-0000-0000-0000-0000000000a1";
    private static final String CART = "00000000-0000-0000-0000-0000000000b1";

    private FreshDatabase database;

    @BeforeEach
    void createDatabase() throws SQLException {
        database = FreshDatabase.create();
    }

    @Test
    void itAppliesOnTopOfADatabaseWithDataAndKeepsTheData() throws SQLException {
        database.flyway().target("6").load().migrate();
        database.execute("INSERT INTO user_account VALUES ('%s', 'a@example.com', 'hash', 'Name', now(), now(), 0)".formatted(USER));

        database.flyway().load().migrate();

        assertThat(database.query("SELECT version, success FROM flyway_schema_history WHERE version = '007'"))
                .containsExactly("007|t");
        assertThat(database.query("SELECT email FROM user_account")).containsExactly("a@example.com");
        assertThat(database.query("SELECT extname FROM pg_extension WHERE extname = 'pg_trgm'")).containsExactly("pg_trgm");
        for (String table : new String[] {"category", "delivery_zone", "branch", "staff_member", "supplier",
                "supplier_category", "delivery_terms", "delivery_zone_terms", "product", "price_import", "offer",
                "price_import_row", "cart", "cart_item", "calculation", "purchase", "sub_order", "sub_order_event"}) {
            assertThat(database.tableExists(table)).as(table).isTrue();
        }
    }

    // ---------------------------------------------------------------- fixtures

    private void seed() throws SQLException {
        database.flyway().load().migrate();
        database.execute("INSERT INTO user_account VALUES ('%s', 'a@example.com', 'hash', 'Name', now(), now(), 0)".formatted(USER));
        database.execute("INSERT INTO organization VALUES ('%s', 'Кафе', 'CAFE', now(), now(), 0)".formatted(CAFE));
        database.execute("INSERT INTO organization VALUES ('%s', 'Поставщик', 'SUPPLIER', now(), now(), 0)".formatted(SUPPLIER_ORG));
        database.execute("""
                INSERT INTO delivery_zone (id, city, name_ru, created_at, updated_at, version)
                VALUES ('%s', 'ALMATY', 'Медеуский район', now(), now(), 0)""".formatted(ZONE));
        database.execute("""
                INSERT INTO category (id, slug, name_ru, created_at, updated_at, version)
                VALUES ('%s', 'dairy', 'Молочные продукты', now(), now(), 0)""".formatted(CATEGORY));
        database.execute("""
                INSERT INTO supplier (id, organization_id, name, source_kind, created_at, updated_at, version)
                VALUES ('%s', '%s', 'Поставщик', 'SUPPLIER', now(), now(), 0)""".formatted(SUPPLIER, SUPPLIER_ORG));
        database.execute("""
                INSERT INTO product (id, category_id, name_ru, brand, base_unit, created_at, updated_at, version)
                VALUES ('%s', '%s', 'Молоко Ёлочка 3,2 %%', 'Простоквашино', 'L', now(), now(), 0)""".formatted(PRODUCT, CATEGORY));
        database.execute("""
                INSERT INTO cart (id, organization_id, created_by, created_at, updated_at, version)
                VALUES ('%s', '%s', '%s', now(), now(), 0)""".formatted(CART, CAFE, USER));
    }

    private static String offer(String priceAmount, String priceCurrency, String priceStatus) {
        return """
                INSERT INTO offer (id, supplier_id, product_id, title, pack_kind, pack_inner_count, pack_content_value,
                    pack_content_unit, price_amount, price_currency, price_per, price_status, source_kind,
                    created_at, updated_at, version)
                VALUES ('%s', '%s', '%s', 'Молоко 1 л', 'CRATE', 6, 1, 'L', %s, %s, 'PACK', '%s', 'SUPPLIER', now(), now(), 0)"""
                .formatted(UUID.randomUUID(), SUPPLIER, PRODUCT, priceAmount, priceCurrency, priceStatus);
    }

    private static String item(String kind, String productId, String quantity, boolean allowOverbuy, String maxOverbuy) {
        return """
                INSERT INTO cart_item (id, cart_id, position, kind, product_id, name, quantity_value, quantity_unit,
                    allow_overbuy, max_overbuy_value, max_overbuy_unit, created_at, updated_at, version)
                VALUES ('%s', '%s', 0, '%s', %s, 'Молоко', %s, 'L', %s, %s, %s, now(), now(), 0)""".formatted(
                UUID.randomUUID(), CART, kind, productId, quantity, allowOverbuy, maxOverbuy,
                "NULL".equals(maxOverbuy) ? "NULL" : "'L'");
    }

    private void assertRejected(String sql, String sqlState) {
        assertThatThrownBy(() -> database.execute(sql))
                .isInstanceOfSatisfying(SQLException.class, e -> assertThat(e.getSQLState()).isEqualTo(sqlState));
    }

    // ---------------------------------------------------------------- catalog

    @Test
    void aKnownPriceAndAnUnknownPriceAreAccepted() throws SQLException {
        seed();

        database.execute(offer("7200.00", "'KZT'", "CONFIRMED_BY_SUPPLIER"));
        database.execute(offer("NULL", "NULL", "UNKNOWN"));

        assertThat(database.query("SELECT count(*) FROM offer")).containsExactly("2");
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', quoteCharacter = '"', textBlock = """
            an unknown price stored as 0         | 0       | 'KZT' | UNKNOWN
            an amount without a currency         | 7200.00 | NULL  | CONFIRMED_BY_SUPPLIER
            a confirmed status without a price   | NULL    | NULL  | CONFIRMED_BY_SUPPLIER
            """)
    void anOfferPriceIsRejected(String rule, String amount, String currency, String status) throws SQLException {
        seed();

        assertRejected(offer(amount, currency, status), CHECK);
    }

    @Test
    void theSearchTextIgnoresCaseAndTreatsYoAsYe() throws SQLException {
        seed();

        assertThat(database.query("SELECT search_text FROM product")).singleElement()
                .satisfies(text -> assertThat(text).contains("молоко елочка").contains("простоквашино").doesNotContain("ё"));
        assertThat(database.query("SELECT count(*) FROM product WHERE search_text LIKE '%елочка%'")).containsExactly("1");
    }

    @Test
    void anUnreviewedProductNamesTheSupplierThatCreatedIt() throws SQLException {
        seed();
        String insert = """
                INSERT INTO product (id, category_id, name_ru, base_unit, review_status, created_by_supplier_id,
                    created_at, updated_at, version)
                VALUES (gen_random_uuid(), '%s', 'Сливки', 'L', 'UNREVIEWED', %s, now(), now(), 0)""";

        database.execute(insert.formatted(CATEGORY, "'" + SUPPLIER + "'"));
        assertRejected(insert.formatted(CATEGORY, "NULL"), CHECK);
    }

    // ---------------------------------------------------------------- delivery

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', quoteCharacter = '"', textBlock = """
            fixed cost is accepted                      | FIXED        | 1500 | NULL  | NULL | 'KZT' | true
            free is accepted without amounts            | FREE         | NULL | NULL  | NULL | NULL  | true
            free from a threshold, otherwise unknown    | FREE_FROM    | NULL | 50000 | NULL | 'KZT' | true
            by agreement is accepted without amounts    | BY_AGREEMENT | NULL | NULL  | NULL | NULL  | true
            fixed cost without an amount                | FIXED        | NULL | NULL  | NULL | NULL  | false
            free with a cost                            | FREE         | 0    | NULL  | NULL | 'KZT' | false
            unknown with a cost                         | UNKNOWN      | 1500 | NULL  | NULL | 'KZT' | false
            free from without a threshold               | FREE_FROM    | NULL | NULL  | 1500 | 'KZT' | false
            """)
    void zoneTermsKeepTheirAmountsConsistent(String rule, String kind, String cost, String threshold, String otherwise,
            String currency, boolean accepted) throws SQLException {
        seed();
        database.execute("""
                INSERT INTO delivery_terms (supplier_id, source_kind, created_at, updated_at, version)
                VALUES ('%s', 'SUPPLIER', now(), now(), 0)""".formatted(SUPPLIER));
        String insert = """
                INSERT INTO delivery_zone_terms (id, supplier_id, zone_id, cost_kind, cost_amount, threshold_amount,
                    otherwise_amount, currency)
                VALUES (gen_random_uuid(), '%s', '%s', '%s', %s, %s, %s, %s)""".formatted(
                SUPPLIER, ZONE, kind, cost, threshold, otherwise, currency);

        if (accepted) {
            database.execute(insert);
            assertThat(database.query("SELECT cost_kind FROM delivery_zone_terms")).as(rule).containsExactly(kind);
        } else {
            assertRejected(insert, CHECK);
        }
    }

    @Test
    void aMinimumOrderAmountOnlyGoesWithTheAmountKind() throws SQLException {
        seed();
        String insert = """
                INSERT INTO delivery_terms (supplier_id, min_order_kind, min_order_amount, min_order_currency,
                    source_kind, created_at, updated_at, version)
                VALUES ('%s', '%s', %s, %s, 'SUPPLIER', now(), now(), 0)""";

        assertRejected(insert.formatted(SUPPLIER, "UNKNOWN", "20000", "'KZT'"), CHECK);
        assertRejected(insert.formatted(SUPPLIER, "AMOUNT", "NULL", "NULL"), CHECK);
        database.execute(insert.formatted(SUPPLIER, "AMOUNT", "20000", "'KZT'"));
    }

    // ---------------------------------------------------------------- identity

    @Test
    void anOrganizationHasAtMostOneDefaultBranchAndAnArchivedBranchIsNotDefault() throws SQLException {
        seed();
        String insert = """
                INSERT INTO branch (id, organization_id, name, city, street, building, delivery_zone_id, is_default,
                    archived, created_at, updated_at, version)
                VALUES (gen_random_uuid(), '%s', 'Филиал', 'ALMATY', 'Абая', '10', '%s', %s, %s, now(), now(), 0)""";

        database.execute(insert.formatted(CAFE, ZONE, true, false));
        database.execute(insert.formatted(CAFE, ZONE, false, false));
        assertRejected(insert.formatted(CAFE, ZONE, true, false), UNIQUE);
        assertRejected(insert.formatted(CAFE, ZONE, true, true), CHECK);
    }

    // ---------------------------------------------------------------- procurement

    @Test
    void aCatalogItemNamesAProductAndACustomItemDoesNot() throws SQLException {
        seed();

        database.execute(item("CATALOG", "'" + PRODUCT + "'", "20", false, "NULL"));
        database.execute(item("CUSTOM", "NULL", "5", false, "NULL"));
        assertRejected(item("CATALOG", "NULL", "20", false, "NULL"), CHECK);
        assertRejected(item("CUSTOM", "'" + PRODUCT + "'", "20", false, "NULL"), CHECK);
    }

    @Test
    void theSameProductIsInANeedOnlyOnce() throws SQLException {
        seed();

        database.execute(item("CATALOG", "'" + PRODUCT + "'", "20", false, "NULL"));
        assertRejected(item("CATALOG", "'" + PRODUCT + "'", "5", false, "NULL"), UNIQUE);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', quoteCharacter = '"', textBlock = """
            a zero quantity                        | 0  | false | NULL
            a negative quantity                    | -1 | false | NULL
            a limit of extra volume without consent | 20 | false | 4
            """)
    void aNeedItemIsRejected(String rule, String quantity, boolean allowOverbuy, String maxOverbuy) throws SQLException {
        seed();

        assertRejected(item("CATALOG", "'" + PRODUCT + "'", quantity, allowOverbuy, maxOverbuy), CHECK);
    }

    @Test
    void extraVolumeWithConsentIsAccepted() throws SQLException {
        seed();

        database.execute(item("CATALOG", "'" + PRODUCT + "'", "20", true, "4"));
    }

    @Test
    void onlySelectedSuppliersModeKeepsSelectedSuppliers() throws SQLException {
        seed();

        assertRejected("UPDATE cart SET selected_supplier_ids = array['%s']::uuid[]".formatted(SUPPLIER), CHECK);
        database.execute("UPDATE cart SET supplier_mode = 'SELECTED_ONLY', selected_supplier_ids = array['%s']::uuid[]"
                .formatted(SUPPLIER));
    }

    @Test
    void aChangeOfTermsKeepsTheNewTermsAndASubOrderBelongsToAPurchase() throws SQLException {
        seed();
        String calculation = UUID.randomUUID().toString();
        String branch = UUID.randomUUID().toString();
        String purchase = UUID.randomUUID().toString();
        String subOrder = UUID.randomUUID().toString();
        database.execute("""
                INSERT INTO branch (id, organization_id, name, city, street, building, created_at, updated_at, version)
                VALUES ('%s', '%s', 'Филиал', 'ALMATY', 'Абая', '10', now(), now(), 0)""".formatted(branch, CAFE));
        database.execute("""
                INSERT INTO calculation (id, cart_id, organization_id, cart_version, outcome, result, created_by, created_at)
                VALUES ('%s', '%s', '%s', 0, 'COMPLETE', '{}', '%s', now())""".formatted(calculation, CART, CAFE, USER));
        database.execute("""
                INSERT INTO purchase (id, organization_id, cart_id, calculation_id, variant_id, branch_id, branch_snapshot,
                    variant_snapshot, created_by, created_at)
                VALUES ('%s', '%s', '%s', '%s', gen_random_uuid(), '%s', '{}', '{}', '%s', now())"""
                .formatted(purchase, CAFE, CART, calculation, branch, USER));
        String subOrderInsert = """
                INSERT INTO sub_order (id, purchase_id, supplier_id, supplier_snapshot, lines, delivery, minimum_order,
                    generated_request_text, request_text, created_at, updated_at, version)
                VALUES ('%s', '%s', '%s', '{}', '[{"id": "x"}]', '{}', '{}', 'Здравствуйте', 'Здравствуйте', now(), now(), 0)""";
        database.execute(subOrderInsert.formatted(subOrder, purchase, SUPPLIER));
        assertRejected(subOrderInsert.formatted(UUID.randomUUID(), UUID.randomUUID(), SUPPLIER), FOREIGN_KEY);
        String event = """
                INSERT INTO sub_order_event (id, sub_order_id, type, at, by_user_id, previous_terms, new_terms)
                VALUES (gen_random_uuid(), '%s', '%s', now(), '%s', %s, %s)""";

        database.execute(event.formatted(subOrder, "MARKED_CHANGED", USER, "'{}'", "'{}'"));
        assertRejected(event.formatted(subOrder, "MARKED_CHANGED", USER, "'{}'", "NULL"), CHECK);
        assertRejected(event.formatted(subOrder, "MARKED_SENT", USER, "'{}'", "NULL"), CHECK);
        assertRejected("INSERT INTO purchase SELECT gen_random_uuid(), organization_id, cart_id, calculation_id, variant_id,"
                + " branch_id, branch_snapshot, desired_delivery_date, variant_snapshot, created_by, created_at FROM purchase",
                UNIQUE);
    }
}
