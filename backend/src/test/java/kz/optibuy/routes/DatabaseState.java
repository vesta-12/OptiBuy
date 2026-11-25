package kz.optibuy.routes;

import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * A fingerprint of all data in the database. It tells a refused request that wrote something, in any table,
 * and needs no updating when a module adds its own. It does not see a write that comes later than the request.
 * <p>
 * A table goes on the list below only with a reason, because whatever is on it can change unnoticed. Rate limit
 * counters ({@code B0-08}) and an audit log ({@code B1-11}) need this; the outbound queue ({@code B0-09}) does not.
 * A background job must be off in every test that runs next to these checks.
 */
public final class DatabaseState {

    /**
     * Sessions change with every request, and the history of Flyway is not data. So a refused delete of a session is not seen here.
     * {@code rate_limit_counter} (B0-08) changes by design on every login and registration, refused ones included: a failed
     * login must count. It holds only HMACs of addresses and e-mails, no business data, and the rate limit tests check it.
     * {@code analytics_supplier_daily} (D-40) is written by a successful read of a café (a profile, the offers of a product):
     * "this café looked at this supplier today" is a counter of the supplier statistics, not data of the organization. A refused
     * read writes nothing, and the analytics tests check what it holds.
     * {@code outbound_message} (B0-09) is deliberately <em>not</em> on the list: a queued e-mail or SMS is an effect of the
     * request, and a refused request must not send one. Its worker and cleanup are off in the tests, so only a request can
     * change it here.
     */
    private static final Set<String> NOT_DATA = Set.of("spring_session", "spring_session_attributes", "flyway_schema_history",
            "rate_limit_counter", "analytics_supplier_daily");

    private final JdbcTemplate jdbc;

    public DatabaseState(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** For a world that needs a row no API creates yet (M-02 catalog: products are seeded by SQL). */
    public JdbcTemplate jdbc() {
        return jdbc;
    }

    public String fingerprint() {
        List<String> tables = jdbc.queryForList("""
                select table_name from information_schema.tables
                where table_schema = 'public' and table_type = 'BASE TABLE' order by table_name""", String.class);
        StringBuilder fingerprint = new StringBuilder();
        for (String table : tables) {
            if (!NOT_DATA.contains(table.toLowerCase(Locale.ROOT))) {
                fingerprint.append(table).append('=').append(jdbc.queryForObject(
                        "select md5(coalesce(string_agg(t::text, ',' order by t::text), '')) from \"" + table + "\" t", String.class)).append(' ');
            }
        }
        return fingerprint.toString();
    }
}
