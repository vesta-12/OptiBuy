package kz.optibuy.procurement.demo;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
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

import kz.optibuy.optimization.OptimizerInput;
import kz.optibuy.optimization.OptimizerResult;
import kz.optibuy.procurement.service.Carts;
import kz.optibuy.procurement.service.CheckoutPreview;
import kz.optibuy.procurement.service.Checkouts;
import kz.optibuy.procurement.service.MarkType;
import kz.optibuy.procurement.service.PurchaseView;
import kz.optibuy.procurement.service.Purchases;
import kz.optibuy.shared.api.ApiException;
import kz.optibuy.shared.api.FieldValidationException;

/**
 * Hosted demo stand only: a believable history of purchases (a year of the demo café, three months of four more cafés), so that
 * the "year of a café" and the statistics of the supplier (D-40) show real numbers. All of it is made-up data.
 * <p>
 * Off unless {@code DEMO_HISTORY_ENABLED} ({@code optibuy.demo.history.enabled}) is {@code true} and the accounts of
 * {@code DemoAccounts} (in {@code catalog.demo}, not exposed to other modules: the literals below point at it) exist. The
 * purchases are made through the real services ({@link Carts}, {@link Checkouts}, {@link Purchases}), so the snapshots and the
 * request texts are genuine; the dates are then moved back in SQL, because the services write the time of now. The extra cafés
 * are rows in SQL, like the accounts (a seed, D-27); their users have a random password nobody knows, so nobody can sign in.
 * <p>
 * Idempotent: the marker is a purchase of the demo café made before 2026-01-01 (a stand is used for real later than that, so a
 * purchase dated before it can only be the history). The facts of the supplier statistics are written by
 * {@code analytics.demo.DemoAnalyticsFacts}.
 */
@Component
@Profile("demo")
@Order(DemoPurchases.ORDER)
public class DemoPurchases implements ApplicationRunner {

    /** After {@code DemoAccounts} (110), whose café, supplier and offers are needed here; before the analytics facts (140). */
    static final int ORDER = 130;

    /** The history starts here (the first purchase is in this month). */
    static final LocalDate HISTORY_START = LocalDate.of(2025, 1, 1);
    private static final ZoneId ALMATY = ZoneId.of("Asia/Almaty");
    /** The marker of "already done": a purchase of the demo café before this instant. */
    private static final Instant MARKER = LocalDate.of(2026, 1, 1).atStartOfDay(ALMATY).toInstant();

    // literals of catalog.demo.DemoAccounts
    private static final String CAFE_EMAIL = "cafe@optibuy.local";
    private static final String SUPPLIER_EMAIL = "supplier@optibuy.local";

    private static final Locale RU = Locale.forLanguageTag("ru");
    private static final Logger log = LoggerFactory.getLogger(DemoPurchases.class);

    private record ExtraCafe(String organization, String user, String name, String district, String street, String building,
            String phone) {
    }

    private static final List<ExtraCafe> EXTRA_CAFES = List.of(
            new ExtraCafe("Кофейня «Достык»", "demo-cafe-1@optibuy.local", "Данияр", "Алмалинский район", "ул. Достык", "89",
                    "+77000000201"),
            new ExtraCafe("Столовая «Береке»", "demo-cafe-2@optibuy.local", "Асель", "Бостандыкский район", "ул. Тимирязева", "42",
                    "+77000000202"),
            new ExtraCafe("Бистро «Арман»", "demo-cafe-3@optibuy.local", "Марат", "Ауэзовский район", "мкр. Аксай-4", "15",
                    "+77000000203"),
            new ExtraCafe("Пекарня «Нан»", "demo-cafe-4@optibuy.local", "Динара", "Медеуский район", "ул. Кунаева", "77",
                    "+77000000204"));

    /** A café that buys: its organization, user and default branch. */
    private record Buyer(UUID organization, UUID user, UUID branch) {
    }

    private record Planned(Buyer buyer, Instant at) {
    }

    private final NamedParameterJdbcTemplate jdbc;
    private final Carts carts;
    private final Checkouts checkouts;
    private final Purchases purchases;
    private final PasswordEncoder passwordEncoder;
    private final boolean enabled;

    DemoPurchases(NamedParameterJdbcTemplate jdbc, Carts carts, Checkouts checkouts, Purchases purchases,
            PasswordEncoder passwordEncoder, @Value("${optibuy.demo.history.enabled:false}") boolean enabled) {
        this.jdbc = jdbc;
        this.carts = carts;
        this.checkouts = checkouts;
        this.purchases = purchases;
        this.passwordEncoder = passwordEncoder;
        this.enabled = enabled;
    }

    @Override
    public void run(ApplicationArguments args) {
        seed();
    }

    /** @return how many purchases were made; 0 when the history is off, the accounts are missing or it was made already */
    public int seed() {
        if (!enabled) {
            log.debug("The demo history is off (optibuy.demo.history.enabled)");
            return 0;
        }
        Buyer main = mainCafe();
        UUID supplierOrganization = single("select m.organization_id from organization_membership m join user_account u on u.id = m.user_id "
                + "join organization o on o.id = m.organization_id where u.email = :email and o.type = 'SUPPLIER'",
                Map.of("email", SUPPLIER_EMAIL));
        UUID supplier = supplierOrganization == null ? null
                : single("select id from supplier where organization_id = :org", Map.of("org", supplierOrganization));
        if (main == null || supplier == null) {
            log.debug("The demo history is skipped: the accounts of the hosted stand are not there");
            return 0;
        }
        boolean done = Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists(select 1 from purchase where organization_id = :org and created_at < :marker)",
                new MapSqlParameterSource("org", main.organization()).addValue("marker", Timestamp.from(MARKER)), Boolean.class));
        if (done) {
            log.debug("The demo history is there already");
            return 0;
        }

        List<Buyer> extras = new ArrayList<>();
        for (ExtraCafe extra : EXTRA_CAFES) {
            Buyer buyer = ensureExtraCafe(extra);
            if (buyer != null) {
                extras.add(buyer);
            }
        }

        Random random = new Random(40);
        List<Planned> plan = schedule(main, extras, random);
        plan.sort(Comparator.comparing(Planned::at));
        Baskets baskets = new Baskets(supplier);
        int made = 0;
        for (Planned planned : plan) {
            try {
                if (buy(planned, baskets, random)) {
                    made++;
                }
            } catch (ApiException failure) {
                log.warn("A purchase of the demo history was not made: {}", failure.getMessage());
                clearCart(planned.buyer());
            } catch (RuntimeException failure) {
                log.warn("A purchase of the demo history failed ({})", failure.getClass().getSimpleName());
                clearCart(planned.buyer());
            }
        }
        clearCart(main);
        extras.forEach(this::clearCart);
        log.info("The demo history is made: {} purchases of {} cafés", made, 1 + extras.size());
        return made;
    }

    // ------------------------------------------------------------------------------------------------- the schedule

    private List<Planned> schedule(Buyer main, List<Buyer> extras, Random random) {
        LocalDate today = LocalDate.now(ALMATY);
        List<Planned> plan = new ArrayList<>();
        for (LocalDate month = HISTORY_START; !month.isAfter(today); month = month.plusMonths(1)) {
            List<LocalDate> days = new ArrayList<>();
            for (LocalDate day = month; day.getMonth() == month.getMonth() && day.isBefore(today); day = day.plusDays(1)) {
                days.add(day);
            }
            for (int i = 0; i < 3 && !days.isEmpty(); i++) {
                plan.add(new Planned(main, at(days.remove(random.nextInt(days.size())), random)));
            }
        }
        for (Buyer extra : extras) {
            for (int i = 0; i < 10; i++) {
                int daysAgo = 1 + random.nextInt(i < 2 ? 30 : 90);
                plan.add(new Planned(extra, at(today.minusDays(daysAgo), random)));
            }
        }
        return plan;
    }

    /** Almaty local time 09:00..19:00, a random minute. */
    private static Instant at(LocalDate day, Random random) {
        return LocalDateTime.of(day, LocalTime.of(9, 0)).plusMinutes(random.nextInt(601)).atZone(ALMATY).toInstant();
    }

    // ------------------------------------------------------------------------------------------------- the baskets

    /** The offers a basket is made of. */
    private final class Baskets {
        final UUID supplier;
        final Map<String, UUID> alma = new LinkedHashMap<>();
        final Map<UUID, BigDecimal> prices = new HashMap<>();
        final List<UUID> others;
        final boolean pickup;

        Baskets(UUID supplier) {
            this.supplier = supplier;
            for (String sku : List.of("AP-001", "AP-002", "AP-003", "AP-004", "AP-005", "AP-006")) {
                UUID id = single("select id from offer where supplier_id = :supplier and sku = :sku",
                        Map.of("supplier", supplier, "sku", sku));
                if (id != null) {
                    alma.put(sku, id);
                }
            }
            jdbc.query("select id, price_amount from offer where supplier_id = :supplier and price_amount is not null",
                    Map.of("supplier", supplier), rs -> {
                        prices.put(rs.getObject("id", UUID.class), rs.getBigDecimal("price_amount"));
                    });
            others = jdbc.queryForList("""
                    select o.id from offer o join supplier s on s.id = o.supplier_id
                    where s.is_demo and s.id <> :supplier and o.status = 'PUBLISHED' and o.visibility = 'PUBLIC'
                      and o.price_amount is not null and o.availability = 'CONFIRMED' order by o.id""",
                    Map.of("supplier", supplier), UUID.class);
            pickup = Boolean.TRUE.equals(jdbc.queryForObject(
                    "select coalesce((select pickup_available from delivery_terms where supplier_id = :supplier), false)",
                    Map.of("supplier", supplier), Boolean.class));
        }

        Map<UUID, Integer> basket(Random random) {
            Map<UUID, Integer> lines = new LinkedHashMap<>();
            if (random.nextDouble() < 0.50) {
                pair(lines, "AP-001", "AP-002", random);
            }
            if (random.nextDouble() < 0.35) {
                pair(lines, "AP-003", "AP-005", random);
            }
            if (random.nextDouble() < 0.25) {
                pair(lines, "AP-004", "AP-006", random);
            }
            List<String> skus = new ArrayList<>(alma.keySet());
            if (lines.isEmpty() && !skus.isEmpty()) {
                add(lines, skus.get(random.nextInt(skus.size())), random);
            }
            if (!skus.isEmpty() && random.nextDouble() < 0.25) {
                add(lines, skus.get(random.nextInt(skus.size())), random);
            }
            // the minimum order of the supplier: raise quantities until its part is about 13 000 tenge
            List<UUID> ids = new ArrayList<>(lines.keySet());
            for (int guard = 0; guard < 40 && !ids.isEmpty() && almaGoods(lines).compareTo(new BigDecimal("13000")) < 0; guard++) {
                lines.merge(ids.get(random.nextInt(ids.size())), 1, Integer::sum);
            }
            if (!others.isEmpty()) {
                for (int i = random.nextInt(3); i > 0; i--) {
                    lines.putIfAbsent(others.get(random.nextInt(others.size())), 1 + random.nextInt(4));
                }
            }
            return lines;
        }

        private BigDecimal almaGoods(Map<UUID, Integer> lines) {
            BigDecimal sum = BigDecimal.ZERO;
            for (Map.Entry<UUID, Integer> line : lines.entrySet()) {
                if (alma.containsValue(line.getKey())) {
                    sum = sum.add(prices.getOrDefault(line.getKey(), BigDecimal.ZERO).multiply(BigDecimal.valueOf(line.getValue())));
                }
            }
            return sum;
        }

        private void pair(Map<UUID, Integer> lines, String a, String b, Random random) {
            add(lines, a, random);
            add(lines, b, random);
        }

        private void add(Map<UUID, Integer> lines, String sku, Random random) {
            UUID id = alma.get(sku);
            if (id != null) {
                lines.putIfAbsent(id, 1 + random.nextInt(4));
            }
        }
    }

    // ------------------------------------------------------------------------------------------------- one purchase

    private boolean buy(Planned planned, Baskets baskets, Random random) {
        Buyer buyer = planned.buyer();
        clearCart(buyer);
        int added = 0;
        for (Map.Entry<UUID, Integer> line : baskets.basket(random).entrySet()) {
            try {
                carts.putLine(buyer.organization(), buyer.user(), buyer.branch(), line.getKey(),
                        BigDecimal.valueOf(line.getValue()), null, RU);
                added++;
            } catch (ApiException | FieldValidationException skipped) {
                // an offer this café cannot see, or a quantity that does not fit the sale unit: the basket goes without it
            }
        }
        if (added == 0) {
            return false;
        }
        if (baskets.pickup && random.nextDouble() < 0.20) {
            try {
                carts.setPickup(buyer.organization(), buyer.user(), buyer.branch(), baskets.supplier, true, RU);
            } catch (ApiException noPickup) {
                // no pickup for this cart: it is delivered
            }
        }
        OptimizerInput.Options options = OptimizerInput.Options.NONE;
        CheckoutPreview preview = checkouts.preview(buyer.organization(), buyer.user(), buyer.branch(), options, RU);
        OptimizerResult.Kind kind = feasible(preview, "AS_IS") ? OptimizerResult.Kind.AS_IS
                : feasible(preview, "FEWER_DELIVERIES") ? OptimizerResult.Kind.FEWER_DELIVERIES : null;
        if (kind == null) {
            log.warn("A purchase of the demo history was skipped: no plan of the cart is feasible");
            clearCart(buyer);
            return false;
        }
        PurchaseView purchase = checkouts.checkout(buyer.organization(), buyer.user(), buyer.branch(), kind, options,
                preview.fingerprint(), LocalDate.now(ALMATY), null, List.of(), RU);

        // the statuses: SENT for all, then confirmed (~70 %), declined (~10 %) or still awaiting
        for (PurchaseView.SubOrderView sub : purchase.subOrders()) {
            long version = purchases.mark(buyer.organization(), buyer.user(), purchase.id(), sub.id(), MarkType.SENT, null, null,
                    sub.version()).version();
            double roll = random.nextDouble();
            if (roll < 0.70) {
                purchases.mark(buyer.organization(), buyer.user(), purchase.id(), sub.id(), MarkType.CONFIRMED, null, null, version);
            } else if (roll < 0.80) {
                purchases.mark(buyer.organization(), buyer.user(), purchase.id(), sub.id(), MarkType.DECLINED,
                        "Нет в наличии на эту дату", null, version);
            }
        }
        backdate(purchase.id(), planned.at(), random);
        return true;
    }

    private static boolean feasible(CheckoutPreview preview, String kind) {
        return preview.plans().stream().anyMatch(plan -> kind.equals(plan.kind()) && plan.feasible());
    }

    private void clearCart(Buyer buyer) {
        try {
            carts.clear(buyer.organization(), buyer.user(), buyer.branch(), RU);
        } catch (RuntimeException ignored) {
            log.debug("The cart of a demo café was not cleared");
        }
    }

    /** The services wrote the time of now; the purchase is moved to the planned instant, its events after it, its cart before it. */
    private void backdate(UUID purchaseId, Instant at, Random random) {
        Instant started = at.minus(6 + random.nextInt(23), ChronoUnit.MINUTES);
        Timestamp stamp = Timestamp.from(at);
        Timestamp start = Timestamp.from(started);
        jdbc.update("update purchase set created_at = :at, cart_started_at = :start where id = :id",
                new MapSqlParameterSource("at", stamp).addValue("start", start).addValue("id", purchaseId));
        UUID cart = single("select cart_id from purchase where id = :id", Map.of("id", purchaseId));
        jdbc.update("update cart set created_at = :start, updated_at = :at where id = :cart",
                new MapSqlParameterSource("start", start).addValue("at", stamp).addValue("cart", cart));
        jdbc.update("update cart_line set added_at = :start, updated_at = :start where cart_id = :cart",
                new MapSqlParameterSource("start", start).addValue("cart", cart));
        List<UUID> subOrders = jdbc.queryForList("select id from sub_order where purchase_id = :id", Map.of("id", purchaseId),
                UUID.class);
        for (UUID sub : subOrders) {
            List<UUID> events = jdbc.queryForList("select id from sub_order_event where sub_order_id = :sub order by at, id",
                    Map.of("sub", sub), UUID.class);
            Instant last = at;
            int minutes = 0;
            for (int i = 0; i < events.size(); i++) {
                if (i > 0) {
                    minutes = Math.min(120, minutes + 10 + random.nextInt(40));
                    last = at.plus(minutes, ChronoUnit.MINUTES);
                }
                jdbc.update("update sub_order_event set at = :at where id = :id",
                        new MapSqlParameterSource("at", Timestamp.from(last)).addValue("id", events.get(i)));
            }
            jdbc.update("update sub_order set created_at = :at, updated_at = :last where id = :id",
                    new MapSqlParameterSource("at", stamp).addValue("last", Timestamp.from(last)).addValue("id", sub));
        }
    }

    // ------------------------------------------------------------------------------------------------- the cafés

    private Buyer mainCafe() {
        List<Map<String, Object>> found = jdbc.queryForList("""
                select u.id as user_id, o.id as organization_id from user_account u
                join organization_membership m on m.user_id = u.id join organization o on o.id = m.organization_id
                where u.email = :email and o.type = 'CAFE' order by o.created_at limit 1""", Map.of("email", CAFE_EMAIL));
        if (found.isEmpty()) {
            return null;
        }
        UUID organization = (UUID) found.getFirst().get("organization_id");
        UUID branch = defaultBranch(organization);
        return branch == null ? null : new Buyer(organization, (UUID) found.getFirst().get("user_id"), branch);
    }

    private UUID defaultBranch(UUID organization) {
        return single("select id from branch where organization_id = :org and not archived order by is_default desc, created_at limit 1",
                Map.of("org", organization));
    }

    /** A café of the history: its user (a password nobody knows), organization, OWNER membership and one default branch. */
    private Buyer ensureExtraCafe(ExtraCafe extra) {
        Timestamp now = Timestamp.from(Instant.now());
        UUID user = single("select id from user_account where email = :email", Map.of("email", extra.user()));
        if (user == null) {
            user = UUID.randomUUID();
            jdbc.update("""
                    insert into user_account (id, email, password_hash, display_name, created_at, updated_at, version)
                    values (:id, :email, :hash, :name, :now, :now, 0)""",
                    new MapSqlParameterSource("id", user).addValue("email", extra.user())
                            .addValue("hash", passwordEncoder.encode(UUID.randomUUID().toString())).addValue("name", extra.name())
                            .addValue("now", now));
        }
        UUID organization = single("""
                select o.id from organization o join organization_membership m on m.organization_id = o.id
                where m.user_id = :user and o.type = 'CAFE' order by o.created_at limit 1""", Map.of("user", user));
        if (organization == null) {
            organization = UUID.randomUUID();
            jdbc.update("insert into organization (id, name, type, created_at, updated_at, version) values (:id, :name, 'CAFE', :now, :now, 0)",
                    new MapSqlParameterSource("id", organization).addValue("name", extra.organization()).addValue("now", now));
            jdbc.update("""
                    insert into organization_membership (id, organization_id, user_id, role, created_at)
                    values (:id, :org, :user, 'OWNER', :now)""",
                    new MapSqlParameterSource("id", UUID.randomUUID()).addValue("org", organization).addValue("user", user)
                            .addValue("now", now));
        }
        UUID branch = defaultBranch(organization);
        if (branch == null) {
            UUID zone = single("select id from delivery_zone where city = 'ALMATY' and name_ru = :ru", Map.of("ru", extra.district()));
            if (zone == null) {
                log.warn("A café of the demo history has no branch: the zone {} is not in the base", extra.district());
                return null;
            }
            branch = UUID.randomUUID();
            jdbc.update("""
                    insert into branch (id, organization_id, name, city, street, building, delivery_zone_id, contact_name, contact_phone,
                        is_default, archived, created_at, updated_at, version)
                    values (:id, :org, :name, 'ALMATY', :street, :building, :zone, :contact, :phone, true, false, :now, :now, 0)""",
                    new MapSqlParameterSource("id", branch).addValue("org", organization).addValue("name", extra.organization())
                            .addValue("street", extra.street()).addValue("building", extra.building()).addValue("zone", zone)
                            .addValue("contact", extra.name()).addValue("phone", extra.phone()).addValue("now", now));
        }
        return new Buyer(organization, user, branch);
    }

    private UUID single(String sql, Map<String, ?> params) {
        List<UUID> found = jdbc.queryForList(sql, params, UUID.class);
        return found.isEmpty() ? null : found.getFirst();
    }
}
