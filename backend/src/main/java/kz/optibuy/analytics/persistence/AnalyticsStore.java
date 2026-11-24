package kz.optibuy.analytics.persistence;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Repository;

/**
 * The tables of the module in SQL ({@code V017__analytics.sql}). The daily rows of a supplier are facts, one per cafe, object and
 * day; the counts are made by counting them. The tables of the pseudonymous analytics have no user and no organization.
 */
@Repository
public class AnalyticsStore {

    /** The offer of a profile view: the nil UUID, so that the key of the row has no null in it. */
    public static final UUID NO_OFFER = new UUID(0, 0);

    public static final String KIND_PROFILE_VIEW = "PROFILE_VIEW";
    public static final String KIND_OFFER_VIEW = "OFFER_VIEW";
    public static final String KIND_CART_ADD = "CART_ADD";

    /** @param kind the kind of fact, {@code count} of rows of the day */
    public record DayKindCount(LocalDate day, String kind, long count) {
    }

    /** One event as it is stored: nothing of the person, only what the page says about itself. */
    public record EventRow(String name, Instant at, String page, String role, String step, String key, Integer durationMs,
            java.math.BigDecimal value) {
    }

    private final NamedParameterJdbcTemplate jdbc;

    AnalyticsStore(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static OffsetDateTime utc(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    // ------------------------------------------------------------------------------------------ a supplier's daily facts

    /** One fact; a second write of the same fact the same day changes nothing. */
    public void recordDaily(UUID supplierId, LocalDate day, UUID cafeOrganizationId, String kind, UUID offerId) {
        jdbc.update("insert into analytics_supplier_daily (supplier_id, day, cafe_organization_id, kind, offer_id) "
                + "values (:supplier, :day, :cafe, :kind, :offer) on conflict do nothing", daily(supplierId, day, cafeOrganizationId, kind, offerId));
    }

    /** The offers a cafe was shown, by supplier: one statement for the whole page. */
    public void recordOffersShown(LocalDate day, UUID cafeOrganizationId, Map<UUID, Set<UUID>> offerIdsBySupplier) {
        List<SqlParameterSource> batch = new ArrayList<>();
        offerIdsBySupplier.forEach((supplier, offers) -> offers
                .forEach(offer -> batch.add(daily(supplier, day, cafeOrganizationId, KIND_OFFER_VIEW, offer))));
        if (!batch.isEmpty()) {
            jdbc.batchUpdate("insert into analytics_supplier_daily (supplier_id, day, cafe_organization_id, kind, offer_id) "
                    + "values (:supplier, :day, :cafe, :kind, :offer) on conflict do nothing", batch.toArray(SqlParameterSource[]::new));
        }
    }

    private static MapSqlParameterSource daily(UUID supplierId, LocalDate day, UUID cafe, String kind, UUID offerId) {
        return new MapSqlParameterSource().addValue("supplier", supplierId).addValue("day", day).addValue("cafe", cafe)
                .addValue("kind", kind).addValue("offer", offerId == null ? NO_OFFER : offerId);
    }

    /** The facts of the period by day and kind. */
    public List<DayKindCount> dailyCounts(UUID supplierId, LocalDate from, LocalDate to) {
        return jdbc.query("select day, kind, count(*) as n from analytics_supplier_daily where supplier_id = :supplier "
                + "and day between :from and :to group by day, kind",
                new MapSqlParameterSource().addValue("supplier", supplierId).addValue("from", from).addValue("to", to),
                (rs, n) -> new DayKindCount(rs.getObject("day", LocalDate.class), rs.getString("kind"), rs.getLong("n")));
    }

    /** How many different cafes opened the profile or saw an offer in the period. */
    public long viewingCafes(UUID supplierId, LocalDate from, LocalDate to) {
        Long count = jdbc.queryForObject("select count(distinct cafe_organization_id) from analytics_supplier_daily "
                + "where supplier_id = :supplier and day between :from and :to and kind in ('PROFILE_VIEW', 'OFFER_VIEW')",
                new MapSqlParameterSource().addValue("supplier", supplierId).addValue("from", from).addValue("to", to), Long.class);
        return count == null ? 0 : count;
    }

    // ------------------------------------------------------------------------------------------ activity of a cafe

    /**
     * Adds seconds to the day of the user under a cap for the whole day (all organizations, all areas); what does not fit is
     * dropped. The whole day of the user is locked for the length of the transaction, so two requests cannot both use the last
     * seconds. The caller opens the transaction.
     *
     * @param seconds by area, in the order the caller wants them to fill the cap
     */
    public void addActivity(UUID organizationId, UUID userId, LocalDate day, Map<String, Integer> seconds, int capSeconds) {
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(:key, 0))",
                new MapSqlParameterSource("key", "cafe-activity:" + userId + ":" + day), (RowCallbackHandler) row -> {
                });
        Long used = jdbc.queryForObject("select coalesce(sum(seconds), 0) from cafe_activity_daily where user_id = :user and day = :day",
                new MapSqlParameterSource().addValue("user", userId).addValue("day", day), Long.class);
        long room = Math.max(0, capSeconds - (used == null ? 0 : used));
        for (Map.Entry<String, Integer> entry : seconds.entrySet()) {
            long add = Math.min(entry.getValue(), room);
            if (add <= 0) {
                continue;
            }
            room -= add;
            jdbc.update("insert into cafe_activity_daily (organization_id, user_id, day, area, seconds) "
                    + "values (:org, :user, :day, :area, :seconds) on conflict (organization_id, user_id, day, area) "
                    + "do update set seconds = cafe_activity_daily.seconds + excluded.seconds",
                    new MapSqlParameterSource().addValue("org", organizationId).addValue("user", userId).addValue("day", day)
                            .addValue("area", entry.getKey()).addValue("seconds", (int) add));
        }
    }

    /** Seconds of the organization (all users) in the days, by area. */
    public Map<String, Long> activitySeconds(UUID organizationId, LocalDate from, LocalDate to) {
        Map<String, Long> byArea = new java.util.LinkedHashMap<>();
        jdbc.query("select area, sum(seconds) as seconds from cafe_activity_daily where organization_id = :org "
                + "and day between :from and :to group by area",
                new MapSqlParameterSource().addValue("org", organizationId).addValue("from", from).addValue("to", to),
                (RowCallbackHandler) rs -> byArea.put(rs.getString("area"), rs.getLong("seconds")));
        return byArea;
    }

    // ------------------------------------------------------------------------------------------ pseudonyms

    public Optional<UUID> findSubject(byte[] key) {
        return jdbc.query("select subject_id from analytics_subject_key where key = :key", new MapSqlParameterSource("key", key),
                (rs, n) -> rs.getObject("subject_id", UUID.class)).stream().findFirst();
    }

    /**
     * Makes the pseudonym of a key. Two first sends of one person at once both try; the key is unique, so one wins, and the
     * other drops the subject it made for nothing and reads the winner. The caller opens the transaction.
     */
    public UUID createSubject(byte[] key, Instant now) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into analytics_subject (id, created_at) values (:id, :at)",
                new MapSqlParameterSource().addValue("id", id).addValue("at", utc(now)));
        int made = jdbc.update("insert into analytics_subject_key (key, subject_id) values (:key, :id) on conflict do nothing",
                new MapSqlParameterSource().addValue("key", key).addValue("id", id));
        if (made == 1) {
            return id;
        }
        jdbc.update("delete from analytics_subject where id = :id", new MapSqlParameterSource("id", id));
        return findSubject(key).orElseThrow();
    }

    public void insertEvents(UUID subjectId, List<EventRow> events) {
        SqlParameterSource[] batch = events.stream().map(event -> (SqlParameterSource) new MapSqlParameterSource()
                .addValue("subject", subjectId).addValue("name", event.name()).addValue("at", utc(event.at()))
                .addValue("page", event.page()).addValue("role", event.role()).addValue("step", event.step())
                .addValue("key", event.key()).addValue("duration", event.durationMs()).addValue("value", event.value()))
                .toArray(SqlParameterSource[]::new);
        jdbc.batchUpdate("insert into analytics_event (subject_id, name, at, page, role, step, key, duration_ms, value) "
                + "values (:subject, :name, :at, :page, :role, :step, :key, :duration, :value)", batch);
    }

    public void insertRating(UUID subjectId, String rating, String comment, String context, Instant at) {
        jdbc.update("insert into app_rating (id, subject_id, rating, comment, context, created_at) "
                + "values (:id, :subject, :rating, :comment, :context, :at)",
                new MapSqlParameterSource().addValue("id", UUID.randomUUID()).addValue("subject", subjectId)
                        .addValue("rating", rating).addValue("comment", comment).addValue("context", context).addValue("at", utc(at)));
    }

    // ------------------------------------------------------------------------------------------ retention

    public int deleteEventsBefore(Instant before) {
        return jdbc.update("delete from analytics_event where at < :before", new MapSqlParameterSource("before", utc(before)));
    }

    public int deleteRatingsBefore(Instant before) {
        return jdbc.update("delete from app_rating where created_at < :before", new MapSqlParameterSource("before", utc(before)));
    }

    /** A pseudonym that has nothing left (no event, no rating) and is older than the retention goes with its key. */
    public int deleteEmptySubjectsBefore(Instant before) {
        return jdbc.update("delete from analytics_subject s where s.created_at < :before "
                + "and not exists (select 1 from analytics_event e where e.subject_id = s.id) "
                + "and not exists (select 1 from app_rating r where r.subject_id = s.id)", new MapSqlParameterSource("before", utc(before)));
    }

    public int deleteActivityBefore(LocalDate day) {
        return jdbc.update("delete from cafe_activity_daily where day < :day", new MapSqlParameterSource("day", day));
    }

    public int deleteDailyBefore(LocalDate day) {
        return jdbc.update("delete from analytics_supplier_daily where day < :day", new MapSqlParameterSource("day", day));
    }
}
