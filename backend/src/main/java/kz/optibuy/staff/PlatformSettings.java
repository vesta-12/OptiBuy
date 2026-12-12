package kz.optibuy.staff;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.shared.api.VersionCheck;

/** The settings that staff changes from the admin panel (D-42): one row of {@code platform_setting}. */
@Service
public class PlatformSettings {

    /** @param showDemoData whether cafés see the test suppliers, their offers and the test products */
    public record Settings(boolean showDemoData, Instant updatedAt, UUID updatedBy, long version) {
    }

    private final NamedParameterJdbcTemplate jdbc;
    private final StaffAccess staff;
    private final StaffJournal journal;

    PlatformSettings(NamedParameterJdbcTemplate jdbc, StaffAccess staff, StaffJournal journal) {
        this.jdbc = jdbc;
        this.staff = staff;
        this.journal = journal;
    }

    /** Read on every catalog request: the change is seen at once, and the row is tiny. */
    @Transactional(readOnly = true)
    public boolean showDemoData() {
        return Boolean.TRUE.equals(jdbc.queryForObject("select show_demo_data from platform_setting where id = 1", Map.of(), Boolean.class));
    }

    @Transactional(readOnly = true)
    public Settings get(UUID userId) {
        staff.requireOperator(userId);
        return read("");
    }

    /** @throws kz.optibuy.shared.api.ApiException 404 for a user who is not staff; 409 {@code CONCURRENT_MODIFICATION} */
    @Transactional
    public Settings update(UUID userId, boolean showDemoData, long version) {
        staff.requireOperator(userId);
        Settings before = read(" for update");
        VersionCheck.require(version, before.version());
        if (before.showDemoData() == showDemoData) {
            return before;
        }
        jdbc.update("""
                update platform_setting set show_demo_data = :show, updated_at = :now, updated_by_user_id = :user, version = version + 1
                where id = 1""", new MapSqlParameterSource("show", showDemoData)
                .addValue("now", Instant.now().atOffset(ZoneOffset.UTC)).addValue("user", userId));
        journal.record(userId, "SETTINGS_UPDATED", "SETTINGS", null, null, Map.of("showDemoData", showDemoData));
        return read("");
    }

    private Settings read(String lock) {
        return jdbc.queryForObject("select * from platform_setting where id = 1" + lock, Map.of(), (rs, n) -> new Settings(
                rs.getBoolean("show_demo_data"), rs.getObject("updated_at", OffsetDateTime.class).toInstant(),
                rs.getObject("updated_by_user_id", UUID.class), rs.getLong("version")));
    }
}
