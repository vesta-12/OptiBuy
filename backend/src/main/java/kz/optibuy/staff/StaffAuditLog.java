package kz.optibuy.staff;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.shared.api.PageRequests;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Reads the journal of service actions for the admin panel (D-42). Writing is {@link StaffJournal}. */
@Service
public class StaffAuditLog {

    /** @param details the changed field names and safe values, a JSON object */
    public record Entry(UUID id, Instant at, UUID actorId, String action, String entityType, UUID entityId, String entityLabel,
            JsonNode details) {
    }

    private static final Map<String, String> SORTABLE = Map.of("at", "at");
    private static final Set<String> COLUMNS = Set.of("at", "id");

    private final NamedParameterJdbcTemplate jdbc;
    private final StaffAccess staff;
    private final JsonMapper json;

    StaffAuditLog(NamedParameterJdbcTemplate jdbc, StaffAccess staff, JsonMapper json) {
        this.jdbc = jdbc;
        this.staff = staff;
        this.json = json;
    }

    /** @throws kz.optibuy.shared.api.ApiException 404 for a user who is not staff; 400 {@code INVALID_SORT} */
    @Transactional(readOnly = true)
    public Page<Entry> page(UUID userId, String entityType, UUID entityId, UUID actorId, Pageable requested) {
        staff.requireOperator(userId);
        Pageable pageable = PageRequests.restrictSort(requested, SORTABLE, Sort.by(Sort.Direction.DESC, "at"));
        List<String> where = new ArrayList<>();
        MapSqlParameterSource params = new MapSqlParameterSource();
        if (entityType != null && !entityType.isBlank()) {
            where.add("entity_type = :type");
            params.addValue("type", entityType);
        }
        if (entityId != null) {
            where.add("entity_id = :entity");
            params.addValue("entity", entityId);
        }
        if (actorId != null) {
            where.add("actor_user_id = :actor");
            params.addValue("actor", actorId);
        }
        String condition = where.isEmpty() ? "" : " where " + String.join(" and ", where);
        long total = jdbc.queryForObject("select count(*) from staff_action" + condition, params, Long.class);
        StringBuilder order = new StringBuilder();
        for (Sort.Order o : pageable.getSort()) {
            if (!COLUMNS.contains(o.getProperty())) {
                throw new IllegalStateException("Unexpected sort column");
            }
            order.append(order.isEmpty() ? "" : ", ").append(o.getProperty()).append(o.isAscending() ? " asc" : " desc");
        }
        params.addValue("limit", pageable.getPageSize()).addValue("offset", pageable.getOffset());
        List<Entry> entries = jdbc.query("select * from staff_action" + condition + " order by " + order
                + " limit :limit offset :offset", params, (rs, n) -> new Entry(rs.getObject("id", UUID.class),
                rs.getObject("at", OffsetDateTime.class).toInstant(), rs.getObject("actor_user_id", UUID.class),
                rs.getString("action"), rs.getString("entity_type"), rs.getObject("entity_id", UUID.class),
                rs.getString("entity_label"), json.readTree(rs.getString("details"))));
        return new PageImpl<>(entries, pageable, total);
    }
}
