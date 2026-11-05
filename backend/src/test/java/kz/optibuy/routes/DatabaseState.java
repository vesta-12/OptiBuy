package kz.optibuy.routes;

import java.util.List;
import java.util.Set;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * A fingerprint of all data in the database. It tells a refused request that wrote something, in any table,
 * and needs no updating when a module adds its own. Sessions are left out, because logging in and reading
 * touch them. The checks run one at a time, so nothing else writes in between.
 */
public final class DatabaseState {

    private static final Set<String> NOT_DATA = Set.of("spring_session", "spring_session_attributes", "flyway_schema_history");

    private final JdbcTemplate jdbc;

    public DatabaseState(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public String fingerprint() {
        List<String> tables = jdbc.queryForList("""
                select table_name from information_schema.tables
                where table_schema = 'public' and table_type = 'BASE TABLE' order by table_name""", String.class);
        StringBuilder fingerprint = new StringBuilder();
        for (String table : tables) {
            if (!NOT_DATA.contains(table.toLowerCase(java.util.Locale.ROOT))) {
                fingerprint.append(table).append('=').append(jdbc.queryForObject(
                        "select md5(coalesce(string_agg(t::text, ',' order by t::text), '')) from \"" + table + "\" t", String.class)).append(' ');
            }
        }
        return fingerprint.toString();
    }
}
