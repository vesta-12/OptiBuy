package kz.optibuy.catalog.demo;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Q-03: the accounts of the hosted demo stand (two cafés and two suppliers), made at start-up from the environment.
 * <p>
 * A hosted stand (Render, free plan) has no shell and no write SQL, so {@code scripts/demo-setup.sh} cannot be used there. When
 * {@code DEMO_ACCOUNTS_PASSWORD} ({@code optibuy.demo.accounts.password}) is set, this runner makes, after the base data of
 * {@link DemoDataLoader}, the accounts below with that one password, hashed by the application's {@link PasswordEncoder}. Empty or
 * absent: it does nothing. The profile {@code demo} only; never in the tests' default context and never in production.
 * There is no operator here (D-42): the administrator of a stand comes from {@code ADMIN_EMAIL} and {@code ADMIN_PASSWORD}.
 * <p>
 * <b>Seeded once (D-42).</b> An account is made only when its user does not exist, with everything that belongs to it. An
 * account that exists is never touched again: no password rewrite, no new verification, no zones, offers or contacts put back
 * after the user removed them. The password is never logged. The rows go in SQL, like the base data: the owner modules have no
 * write contract for this (a seed, not a feature, D-27). The supplier's profile and offers carry the internal flags
 * {@code is_demo} / {@code DEMO} so that they are found and removed before a real pilot; nothing visible says so (D-29).
 * <p>
 * {@code supplier@} runs "ТОО «Алма Продукт»", a supplier of its own; {@code supplier2@} is the owner of an organization that
 * manages the demo supplier "Фреш Маркет" of {@link DemoDataLoader}, so its cabinet has the whole catalog of that supplier.
 */
@Component
@Profile("demo")
@Order(DemoAccounts.ORDER)
public class DemoAccounts implements ApplicationRunner {

    /** After {@link DemoDataLoader}: the zones, products and categories it makes are needed here. */
    static final int ORDER = DemoDataLoader.ORDER + 10;

    public static final String CAFE_EMAIL = "cafe@optibuy.local";
    public static final String SUPPLIER_EMAIL = "supplier@optibuy.local";
    public static final String CAFE2_EMAIL = "cafe2@optibuy.local";
    public static final String SUPPLIER2_EMAIL = "supplier2@optibuy.local";

    static final String CAFE_ORGANIZATION = "Кафе «Самал»";
    static final String CAFE2_ORGANIZATION = "Кофейня «Арома»";
    static final String SUPPLIER_ORGANIZATION = "ТОО «Алма Продукт»";
    static final String SUPPLIER2_ORGANIZATION = "ТОО «Фреш Маркет»";
    /** The demo supplier of {@link DemoDataLoader} that the organization of {@code supplier2@} manages. */
    static final String MANAGED_SUPPLIER = "Фреш Маркет";
    private static final String BRANCH2_DISTRICT = "Бостандыкский район";
    private static final String BRANCH_DISTRICT = "Алмалинский район";

    private static final Logger log = LoggerFactory.getLogger(DemoAccounts.class);

    /** The categories the supplier works in (slugs of the base). */
    private static final List<String> SUPPLIER_CATEGORIES = List.of("demo-dairy", "demo-produce", "demo-grocery", "demo-oils");

    /** Synthetic channels: a number of the demo range and a mailbox on the example domain; they reach nobody. */
    private static final String CONTACTS = "[{\"kind\":\"WHATSAPP\",\"value\":\"+77000000101\",\"label\":\"WhatsApp\",\"preferred\":true},"
            + "{\"kind\":\"EMAIL\",\"value\":\"sales@alma-product.example\",\"label\":\"Почта\",\"preferred\":false}]";

    /** A district with its own kind of terms. */
    private record Zone(String district, String kind, Integer cost, Integer threshold, Integer otherwise, int leadDays,
            String days, String cutoff) {
    }

    private static final List<Zone> ZONES = List.of(
            new Zone("Алмалинский район", "FIXED", 2000, null, null, 1, "{MON,TUE,WED,THU,FRI,SAT}", "16:00"),
            new Zone("Бостандыкский район", "FIXED", 2500, null, null, 1, "{MON,TUE,WED,THU,FRI,SAT}", "16:00"),
            new Zone("Ауэзовский район", "FREE_FROM", null, 25000, 2500, 2, "{TUE,THU,SAT}", "15:00"),
            new Zone("Медеуский район", "FREE_FROM", null, 30000, 3000, 2, "{MON,WED,FRI}", "15:00"),
            new Zone("Алатауский район", "FIXED", 3000, null, null, 2, "{TUE,THU,SAT}", "15:00"),
            new Zone("Жетысуский район", "FIXED", 3000, null, null, 2, "{MON,WED,FRI}", "15:00"),
            new Zone("Наурызбайский район", "FREE_FROM", null, 35000, 3500, 2, "{TUE,THU,SAT}", "15:00"),
            new Zone("Турксибский район", "FIXED", 3000, null, null, 2, "{MON,WED,FRI}", "15:00"));

    /** An offer: article, the product (by name), pack kind, packs inside, content of one, its unit, price per pack. */
    private record Offer(String sku, String product, String packKind, int inner, String content, String unit, int price) {
    }

    private static final List<Offer> OFFERS = List.of(
            new Offer("AP-001", "Молоко 3,2 % 1 л", "BOX", 12, "1", "L", 9400),
            new Offer("AP-002", "Кефир 2,5 % 1 л", "BOX", 12, "1", "L", 9900),
            new Offer("AP-003", "Картофель мытый", "BAG", 1, "25", "KG", 6500),
            new Offer("AP-004", "Сахар-песок 1 кг", "BAG", 1, "50", "KG", 21500),
            new Offer("AP-005", "Масло подсолнечное рафинированное 5 л", "BOX", 3, "5", "L", 14700),
            new Offer("AP-006", "Рис длиннозёрный", "BAG", 1, "25", "KG", 17500));

    private final NamedParameterJdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final PasswordEncoder passwordEncoder;
    private final String password;

    DemoAccounts(NamedParameterJdbcTemplate jdbc, PlatformTransactionManager transactionManager, PasswordEncoder passwordEncoder,
            @Value("${optibuy.demo.accounts.password:}") String password) {
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(transactionManager);
        this.passwordEncoder = passwordEncoder;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        ensure(password);
    }

    /**
     * Makes the accounts whose user is missing. An account that exists is not touched.
     *
     * @param plainPassword the password of the accounts that are made; {@code null} or blank does nothing
     * @return whether the accounts were ensured
     */
    public boolean ensure(String plainPassword) {
        if (plainPassword == null || plainPassword.isBlank()) {
            return false;
        }
        transaction.executeWithoutResult(status -> {
            Instant now = Instant.now();
            ensureCafe(CAFE_EMAIL, "Айгерим", CAFE_ORGANIZATION, BRANCH_DISTRICT, "Кафе «Самал» на Жибек Жолы", "ул. Жибек Жолы", "50",
                    "+77000000001", plainPassword, now);
            ensureCafe(CAFE2_EMAIL, "Данара", CAFE2_ORGANIZATION, BRANCH2_DISTRICT, "Кофейня «Арома» на Аль-Фараби", "пр. Аль-Фараби", "19",
                    "+77000000002", plainPassword, now);
            ensureSupplier(plainPassword, now);
            ensureManagingSupplier(plainPassword, now);
        });
        log.info("Accounts for the hosted stand are in place: {}, {}, {}, {}", CAFE_EMAIL, CAFE2_EMAIL, SUPPLIER_EMAIL, SUPPLIER2_EMAIL);
        return true;
    }

    // ------------------------------------------------------------------------------------------------- users

    /** The new user, or {@code null} when the e-mail has a user already: such an account is never touched (D-42). */
    private UUID createUser(String email, String displayName, String plainPassword, Instant now) {
        boolean exists = Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from user_account where email = :email)",
                Map.of("email", email), Boolean.class));
        if (exists) {
            return null;
        }
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into user_account (id, email, password_hash, display_name, created_at, updated_at, version)
                values (:id, :email, :hash, :name, :now, :now, 0)""",
                new MapSqlParameterSource("id", id).addValue("email", email).addValue("hash", passwordEncoder.encode(plainPassword))
                        .addValue("name", displayName).addValue("now", Timestamp.from(now)));
        return id;
    }

    /** A new organization of the type, with the user as its OWNER. */
    private UUID createOrganization(UUID user, String name, String type, Instant now) {
        UUID id = UUID.randomUUID();
        Timestamp stamp = Timestamp.from(now);
        jdbc.update("insert into organization (id, name, type, created_at, updated_at, version) values (:id, :name, :type, :now, :now, 0)",
                new MapSqlParameterSource("id", id).addValue("name", name).addValue("type", type).addValue("now", stamp));
        jdbc.update("""
                insert into organization_membership (id, organization_id, user_id, role, created_at)
                values (:id, :organization, :user, 'OWNER', :now)""",
                new MapSqlParameterSource("id", UUID.randomUUID()).addValue("organization", id).addValue("user", user).addValue("now", stamp));
        return id;
    }

    private UUID zoneId(String district) {
        List<UUID> found = jdbc.queryForList("select id from delivery_zone where city = 'ALMATY' and name_ru = :ru",
                Map.of("ru", district), UUID.class);
        return found.isEmpty() ? null : found.getFirst();
    }

    // ------------------------------------------------------------------------------------------------- the café

    private void ensureCafe(String email, String userName, String organizationName, String district, String branchName, String street,
            String building, String phone, String plainPassword, Instant now) {
        UUID user = createUser(email, userName, plainPassword, now);
        if (user == null) {
            return;
        }
        UUID organization = createOrganization(user, organizationName, "CAFE", now);
        UUID zone = zoneId(district);
        if (zone == null) {
            log.warn("The café {} of the hosted stand has no branch: the zone {} is not in the base", email, district);
            return;
        }
        jdbc.update("""
                insert into branch (id, organization_id, name, city, street, building, delivery_zone_id, contact_name, contact_phone,
                    is_default, archived, created_at, updated_at, version)
                values (:id, :organization, :name, 'ALMATY', :street, :building, :zone, :contact, :phone, true, false, :now, :now, 0)""",
                new MapSqlParameterSource("id", UUID.randomUUID()).addValue("organization", organization)
                        .addValue("name", branchName).addValue("street", street).addValue("building", building)
                        .addValue("zone", zone).addValue("contact", userName).addValue("phone", phone)
                        .addValue("now", Timestamp.from(now)));
    }

    // ------------------------------------------------------------------------------------------------- the supplier

    private void ensureSupplier(String plainPassword, Instant now) {
        UUID user = createUser(SUPPLIER_EMAIL, "Ержан", plainPassword, now);
        if (user == null) {
            return;
        }
        UUID organization = createOrganization(user, SUPPLIER_ORGANIZATION, "SUPPLIER", now);
        Timestamp stamp = Timestamp.from(now);
        UUID supplier = UUID.randomUUID();
        // D-37: an invented address in Almaty (a real street, an invented building)
        jdbc.update("""
                insert into supplier (id, organization_id, name, legal_name, description_ru, description_kk, contacts,
                    verification_status, published_at, source_kind, is_demo, address_city, address_street, address_building,
                    address_comment, address_lat, address_lng, created_at, updated_at, version)
                values (:id, :organization, :name, :name, :ru, :kk, cast(:contacts as jsonb), 'VERIFIED', :now, 'SUPPLIER', true,
                    'ALMATY', 'пр. Абая', '150', 'Склад во дворе, въезд со стороны ул. Тулебаева', 43.238900, 76.910700, :now, :now, 0)""",
                new MapSqlParameterSource("id", supplier).addValue("organization", organization).addValue("name", SUPPLIER_ORGANIZATION)
                        .addValue("ru", "Молочные продукты, овощи, бакалея и масла для кафе и ресторанов.")
                        .addValue("kk", "Кафелер мен мейрамханаларға арналған сүт өнімдері, көкөністер, бакалея және майлар.")
                        .addValue("contacts", CONTACTS).addValue("now", stamp));
        for (String slug : SUPPLIER_CATEGORIES) {
            jdbc.update("""
                    insert into supplier_category (supplier_id, category_id) select :supplier, id from category where slug = :slug
                    on conflict do nothing""", Map.of("supplier", supplier, "slug", slug));
        }
        ensureDeliveryTerms(supplier, stamp);
        ensureOffers(supplier, stamp);
    }

    /**
     * {@code supplier2@}: the owner of an organization that manages the demo supplier "Фреш Маркет". The profile, the terms and the
     * offers are the ones of the base; only the link to the organization is made, and only when nobody manages the supplier yet.
     */
    private void ensureManagingSupplier(String plainPassword, Instant now) {
        UUID user = createUser(SUPPLIER2_EMAIL, "Асель", plainPassword, now);
        if (user == null) {
            return;
        }
        UUID organization = createOrganization(user, SUPPLIER2_ORGANIZATION, "SUPPLIER", now);
        int linked = jdbc.update("""
                update supplier set organization_id = :organization, updated_at = :now
                where is_demo and name = :name and organization_id is null""",
                new MapSqlParameterSource("organization", organization).addValue("name", MANAGED_SUPPLIER)
                        .addValue("now", Timestamp.from(now)));
        if (linked == 0) {
            log.warn("The supplier {} of the hosted stand is not in the base or is managed already: {} manages nothing", MANAGED_SUPPLIER,
                    SUPPLIER2_EMAIL);
        }
    }

    private void ensureDeliveryTerms(UUID supplier, Timestamp stamp) {
        jdbc.update("""
                insert into delivery_terms (supplier_id, min_order_kind, min_order_amount, min_order_currency,
                    min_order_includes_delivery, notes_ru, notes_kk, source_kind, source_label, created_at, updated_at, version)
                values (:id, 'AMOUNT', 12000, 'KZT', 'NO', :ru, :kk, 'DEMO', :label, :now, :now, 0) on conflict (supplier_id) do nothing""",
                new MapSqlParameterSource("id", supplier).addValue("ru", "Заказ до 16:00 — доставка на следующий день.")
                        .addValue("kk", "Сағат 16:00-ге дейін тапсырыс берсеңіз, келесі күні жеткізеді.")
                        .addValue("label", DemoDataLoader.SOURCE_LABEL).addValue("now", stamp));
        for (Zone zone : ZONES) {
            UUID zoneId = zoneId(zone.district());
            if (zoneId == null) {
                continue;
            }
            boolean money = zone.cost() != null || zone.threshold() != null;
            jdbc.update("""
                    insert into delivery_zone_terms (id, supplier_id, zone_id, cost_kind, cost_amount, threshold_amount,
                        otherwise_amount, currency, lead_time_days, delivery_days, cutoff_time)
                    values (:id, :supplier, :zone, :kind, :cost, :threshold, :otherwise, :currency, :lead,
                        cast(:days as varchar(3)[]), cast(:cutoff as time))
                    on conflict (supplier_id, zone_id) do nothing""",
                    new MapSqlParameterSource("id", UUID.randomUUID()).addValue("supplier", supplier).addValue("zone", zoneId)
                            .addValue("kind", zone.kind()).addValue("cost", zone.cost()).addValue("threshold", zone.threshold())
                            .addValue("otherwise", zone.otherwise()).addValue("currency", money ? "KZT" : null)
                            .addValue("lead", zone.leadDays()).addValue("days", zone.days()).addValue("cutoff", zone.cutoff()));
        }
    }

    /** Published offers of existing products, so that the supplier's cabinet is not empty; an article that exists is not touched. */
    private void ensureOffers(UUID supplier, Timestamp stamp) {
        for (Offer offer : OFFERS) {
            List<Map<String, Object>> product = jdbc.queryForList(
                    "select id, category_id from product where is_demo and not archived and name_ru = :name",
                    Map.of("name", offer.product()));
            if (product.isEmpty()) {
                log.warn("The supplier of the hosted stand has no offer {}: the product is not in the base", offer.sku());
                continue;
            }
            jdbc.update("""
                    insert into offer (id, supplier_id, product_id, category_id, title, sku, attributes, match_status, match_review,
                        pack_kind, pack_inner_count, pack_content_value, pack_content_unit, price_amount, price_currency, price_per,
                        price_status, price_updated_at, availability, availability_updated_at, status, visibility, source_kind,
                        source_label, is_demo, created_at, updated_at, version)
                    select :id, :supplier, :product, :category, :title, :sku, '[]'::jsonb, 'EXACT', 'CONFIRMED',
                        :packKind, :inner, cast(:content as numeric), :unit, :price, 'KZT', 'PACK',
                        'CONFIRMED_BY_SUPPLIER', :now, 'CONFIRMED', :now, 'PUBLISHED', 'PUBLIC', 'DEMO',
                        :label, true, :now, :now, 0
                    where not exists (select 1 from offer where supplier_id = :supplier and sku = :sku)""",
                    new MapSqlParameterSource("id", UUID.randomUUID()).addValue("supplier", supplier)
                            .addValue("product", product.getFirst().get("id")).addValue("category", product.getFirst().get("category_id"))
                            .addValue("title", offer.product()).addValue("sku", offer.sku()).addValue("packKind", offer.packKind())
                            .addValue("inner", offer.inner()).addValue("content", offer.content()).addValue("unit", offer.unit())
                            .addValue("price", offer.price()).addValue("label", DemoDataLoader.SOURCE_LABEL).addValue("now", stamp));
        }
    }
}
