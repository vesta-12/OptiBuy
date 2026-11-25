package kz.optibuy.analytics.demo;

import java.sql.Date;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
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
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Hosted demo stand only: the daily facts that go with the made-up purchases of {@code procurement.demo.DemoPurchases} (views,
 * cart additions, the time cafés spent on the screens), so that the statistics of the supplier and the "year of a café" (D-40)
 * show numbers. All of it is made up.
 * <p>
 * Off unless {@code optibuy.demo.history.enabled} is {@code true} and the accounts of {@code DemoAccounts} exist (the literals
 * below point at it: it is not exposed to this module). Plain SQL into the tables of this module; the purchases and sub-orders
 * are only read, in SQL, which is acceptable for a demo seed (a seed, not a feature, D-27). Idempotent: when the supplier already
 * has a daily fact older than yesterday, nothing is done. Only the last {@value #DAILY_DAYS} days are written, because the
 * retention of the daily facts is 400 days and the cleanup would delete older ones at once.
 */
@Component
@Profile("demo")
@Order(DemoAnalyticsFacts.ORDER)
public class DemoAnalyticsFacts implements ApplicationRunner {

    /** After {@code DemoPurchases} (130), whose purchases these facts follow. */
    static final int ORDER = 140;

    private static final int DAILY_DAYS = 395;
    private static final int VIEW_DAYS = 120;
    private static final UUID NO_OFFER = new UUID(0, 0);
    private static final ZoneId ALMATY = ZoneId.of("Asia/Almaty");

    // literals of catalog.demo.DemoAccounts and procurement.demo.DemoPurchases
    private static final List<String> CAFE_EMAILS = List.of("cafe@optibuy.local", "demo-cafe-1@optibuy.local",
            "demo-cafe-2@optibuy.local", "demo-cafe-3@optibuy.local", "demo-cafe-4@optibuy.local");
    private static final String SUPPLIER_EMAIL = "supplier@optibuy.local";

    private static final Logger log = LoggerFactory.getLogger(DemoAnalyticsFacts.class);

    private record Cafe(UUID organization, UUID user) {
    }

    private record Bought(UUID supplier, LocalDate day, UUID cafe, UUID offer) {
    }

    private static final String INSERT_DAILY = "insert into analytics_supplier_daily (supplier_id, day, cafe_organization_id, kind, offer_id) "
            + "values (:supplier, :day, :cafe, :kind, :offer) on conflict do nothing";

    private final NamedParameterJdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final boolean enabled;

    DemoAnalyticsFacts(NamedParameterJdbcTemplate jdbc, PlatformTransactionManager transactionManager,
            @Value("${optibuy.demo.history.enabled:false}") boolean enabled) {
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(transactionManager);
        this.enabled = enabled;
    }

    @Override
    public void run(ApplicationArguments args) {
        seed();
    }

    /** @return how many rows were written; 0 when the history is off, the accounts are missing or the facts are there already */
    public int seed() {
        if (!enabled) {
            log.debug("The demo analytics facts are off (optibuy.demo.history.enabled)");
            return 0;
        }
        List<Cafe> cafes = cafes();
        UUID alma = jdbc.queryForList("""
                select s.id from supplier s join organization_membership m on m.organization_id = s.organization_id
                join user_account u on u.id = m.user_id where u.email = :email""", Map.of("email", SUPPLIER_EMAIL), UUID.class).stream()
                .findFirst().orElse(null);
        if (alma == null || cafes.isEmpty() || !cafes.getFirst().user().equals(userOf(CAFE_EMAILS.getFirst()))) {
            log.debug("The demo analytics facts are skipped: the accounts of the hosted stand are not there");
            return 0;
        }
        LocalDate today = LocalDate.now(ALMATY);
        boolean done = Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists(select 1 from analytics_supplier_daily where supplier_id = :supplier and day < :limit)",
                new MapSqlParameterSource("supplier", alma).addValue("limit", Date.valueOf(today.minusDays(1))), Boolean.class));
        if (done) {
            log.debug("The demo analytics facts are there already");
            return 0;
        }
        Integer written = transaction.execute(status -> write(cafes, alma, today));
        log.info("The demo analytics facts are made: {} rows", written);
        return written == null ? 0 : written;
    }

    private int write(List<Cafe> cafes, UUID alma, LocalDate today) {
        Random random = new Random(41);
        List<UUID> cafeOrganizations = cafes.stream().map(Cafe::organization).toList();
        // today's rows that the listener wrote while the purchases were made
        jdbc.update("delete from analytics_supplier_daily where cafe_organization_id in (:cafes)", Map.of("cafes", cafeOrganizations));

        LocalDate first = today.minusDays(DAILY_DAYS);
        List<Bought> bought = jdbc.query("""
                select s.supplier_id, (p.created_at at time zone 'Asia/Almaty')::date as day, p.organization_id, l ->> 'offerId' as offer_id
                from sub_order s join purchase p on p.id = s.purchase_id join supplier sup on sup.id = s.supplier_id
                cross join lateral jsonb_array_elements(s.lines) l
                where p.organization_id in (:cafes) and l ->> 'offerId' is not null and (sup.is_demo or sup.id = :alma)
                  and (p.created_at at time zone 'Asia/Almaty')::date >= :first and (p.created_at at time zone 'Asia/Almaty')::date < :today
                order by p.created_at, s.supplier_id, offer_id""",
                new MapSqlParameterSource("cafes", cafeOrganizations).addValue("alma", alma).addValue("first", Date.valueOf(first))
                        .addValue("today", Date.valueOf(today)),
                (rs, n) -> new Bought(rs.getObject("supplier_id", UUID.class), rs.getObject("day", LocalDate.class),
                        rs.getObject("organization_id", UUID.class), UUID.fromString(rs.getString("offer_id"))));

        List<SqlParameterSource> rows = new ArrayList<>();
        Set<String> profileDays = new HashSet<>();
        for (Bought line : bought) {
            rows.add(daily(line.supplier(), line.day(), line.cafe(), "CART_ADD", line.offer()));
            rows.add(daily(line.supplier(), line.day(), line.cafe(), "OFFER_VIEW", line.offer()));
            // about 40 % of the days a cafe bought from a supplier it also looked at the profile
            if (profileDays.add(line.supplier() + "/" + line.day() + "/" + line.cafe()) && random.nextDouble() < 0.40) {
                rows.add(daily(line.supplier(), line.day(), line.cafe(), "PROFILE_VIEW", NO_OFFER));
            }
        }

        // the supplier of the demo account is looked at on the other days as well
        List<UUID> offers = jdbc.queryForList("select id from offer where supplier_id = :supplier order by id", Map.of("supplier", alma),
                UUID.class);
        for (int ago = 1; ago <= VIEW_DAYS; ago++) {
            LocalDate day = today.minusDays(ago);
            if (!offers.isEmpty() && random.nextDouble() < 0.30) {
                for (int i = 1 + random.nextInt(4); i > 0; i--) {
                    rows.add(daily(alma, day, cafes.get(random.nextInt(cafes.size())).organization(), "OFFER_VIEW",
                            offers.get(random.nextInt(offers.size()))));
                }
            }
            if (random.nextDouble() < 0.15) {
                rows.add(daily(alma, day, cafes.get(random.nextInt(cafes.size())).organization(), "PROFILE_VIEW", NO_OFFER));
            }
        }
        int written = count(jdbc.batchUpdate(INSERT_DAILY, rows.toArray(SqlParameterSource[]::new)));

        written += activity(cafes, bought, today, random);
        return written;
    }

    /** Seconds on the purchase screens: on each purchase day, and a little on the next day. */
    private int activity(List<Cafe> cafes, List<Bought> bought, LocalDate today, Random random) {
        Map<UUID, UUID> userOf = new java.util.HashMap<>();
        cafes.forEach(cafe -> userOf.put(cafe.organization(), cafe.user()));
        Set<String> seen = new HashSet<>();
        List<SqlParameterSource> rows = new ArrayList<>();
        LocalDate limit = today.minusDays(1090);
        for (Bought line : bought) {
            if (line.day().isBefore(limit) || !seen.add(line.cafe() + "/" + line.day())) {
                continue;
            }
            UUID user = userOf.get(line.cafe());
            rows.add(activity(line.cafe(), user, line.day(), "CATALOG", 300 + random.nextInt(601)));
            rows.add(activity(line.cafe(), user, line.day(), "PRODUCT", 120 + random.nextInt(301)));
            rows.add(activity(line.cafe(), user, line.day(), "SUPPLIERS", random.nextInt(241)));
            rows.add(activity(line.cafe(), user, line.day(), "CART", 120 + random.nextInt(241)));
            rows.add(activity(line.cafe(), user, line.day(), "CHECKOUT", 60 + random.nextInt(181)));
            rows.add(activity(line.cafe(), user, line.day(), "PURCHASES", 60 + random.nextInt(241)));
            if (random.nextDouble() < 0.10) {
                rows.add(activity(line.cafe(), user, line.day(), "SOURCING", random.nextInt(181)));
            }
            if (line.day().plusDays(1).isBefore(today)) {
                rows.add(activity(line.cafe(), user, line.day().plusDays(1), "PURCHASES", 60 + random.nextInt(141)));
            }
        }
        return count(jdbc.batchUpdate("insert into cafe_activity_daily (organization_id, user_id, day, area, seconds) "
                + "values (:org, :user, :day, :area, :seconds) on conflict do nothing", rows.toArray(SqlParameterSource[]::new)));
    }

    private static SqlParameterSource daily(UUID supplier, LocalDate day, UUID cafe, String kind, UUID offer) {
        return new MapSqlParameterSource("supplier", supplier).addValue("day", Date.valueOf(day)).addValue("cafe", cafe)
                .addValue("kind", kind).addValue("offer", offer);
    }

    private static SqlParameterSource activity(UUID organization, UUID user, LocalDate day, String area, int seconds) {
        return new MapSqlParameterSource("org", organization).addValue("user", user).addValue("day", Date.valueOf(day))
                .addValue("area", area).addValue("seconds", seconds);
    }

    private static int count(int[] results) {
        int sum = 0;
        for (int result : results) {
            sum += Math.max(result, 0);
        }
        return sum;
    }

    // ------------------------------------------------------------------------------------------------- the cafés

    private UUID userOf(String email) {
        return jdbc.queryForList("select id from user_account where email = :email", Map.of("email", email), UUID.class).stream()
                .findFirst().orElse(null);
    }

    /** The demo cafés that exist: the main one first, then the extra ones; each with its owner. */
    private List<Cafe> cafes() {
        List<Cafe> cafes = new ArrayList<>();
        for (String email : CAFE_EMAILS) {
            List<Map<String, Object>> found = jdbc.queryForList("""
                    select u.id as user_id, o.id as organization_id from user_account u
                    join organization_membership m on m.user_id = u.id join organization o on o.id = m.organization_id
                    where u.email = :email and o.type = 'CAFE' order by o.created_at limit 1""", Map.of("email", email));
            if (!found.isEmpty()) {
                cafes.add(new Cafe((UUID) found.getFirst().get("organization_id"), (UUID) found.getFirst().get("user_id")));
            }
        }
        return cafes;
    }
}
