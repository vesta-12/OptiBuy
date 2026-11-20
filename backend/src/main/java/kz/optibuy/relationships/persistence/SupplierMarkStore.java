package kz.optibuy.relationships.persistence;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import kz.optibuy.relationships.SupplierMarksLookup;

/** The table {@code supplier_mark} in SQL. Every query names the organization: a cafe never reaches the marks of another. */
@Repository
public class SupplierMarkStore implements SupplierMarksLookup {

    private static final String MINE_MARK = "MINE";
    private static final String BLOCKED_MARK = "BLOCKED";

    private final NamedParameterJdbcTemplate jdbc;

    SupplierMarkStore(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Set<UUID> mine(UUID organizationId) {
        return suppliers(organizationId, MINE_MARK);
    }

    @Override
    public Set<UUID> blocked(UUID organizationId) {
        return suppliers(organizationId, BLOCKED_MARK);
    }

    /** One mark per supplier: a new mark replaces the old one. */
    public void put(UUID organizationId, UUID supplierId, String mark, UUID userId, Instant now) {
        jdbc.update("""
                insert into supplier_mark (organization_id, supplier_id, mark, marked_by_user_id, marked_at)
                values (:org, :supplier, :mark, :user, :at)
                on conflict (organization_id, supplier_id)
                do update set mark = excluded.mark, marked_by_user_id = excluded.marked_by_user_id, marked_at = excluded.marked_at""",
                new MapSqlParameterSource().addValue("org", organizationId).addValue("supplier", supplierId)
                        .addValue("mark", mark).addValue("user", userId).addValue("at", Timestamp.from(now)));
    }

    /** Nothing to remove is not an error. */
    public void remove(UUID organizationId, UUID supplierId) {
        jdbc.update("delete from supplier_mark where organization_id = :org and supplier_id = :supplier",
                new MapSqlParameterSource().addValue("org", organizationId).addValue("supplier", supplierId));
    }

    private Set<UUID> suppliers(UUID organizationId, String mark) {
        return new LinkedHashSet<>(jdbc.query(
                "select supplier_id from supplier_mark where organization_id = :org and mark = :mark order by marked_at, supplier_id",
                new MapSqlParameterSource().addValue("org", organizationId).addValue("mark", mark),
                (row, number) -> row.getObject("supplier_id", UUID.class)));
    }
}
