package kz.optibuy.procurement.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The stored calculations (table {@code calculation}, M-08). A calculation is a snapshot: it is written once and never
 * changed, and every read goes through the need <em>and</em> the organization it belongs to. The result is JSONB that
 * is read as text; what it means is {@code procurement.service}'s business.
 */
@Repository
public class CalculationStore {

    /** A row as stored; {@code resultJson} is the contract's {@code Calculation} without the fields computed on read. */
    public record StoredCalculation(UUID id, UUID cartId, long cartVersion, String outcome, String resultJson, Instant createdAt) {
    }

    private static final String COLUMNS = "id, cart_id, cart_version, outcome, result::text as result_text, created_at";

    private final NamedParameterJdbcTemplate jdbc;

    CalculationStore(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(UUID id, UUID cartId, UUID organizationId, long cartVersion, String outcome, String resultJson,
            UUID createdBy, Instant createdAt) {
        jdbc.update("insert into calculation (id, cart_id, organization_id, cart_version, outcome, result, created_by, created_at) "
                + "values (:id, :cartId, :organizationId, :cartVersion, :outcome, cast(:result as jsonb), :createdBy, :createdAt)",
                new MapSqlParameterSource().addValue("id", id).addValue("cartId", cartId)
                        .addValue("organizationId", organizationId).addValue("cartVersion", cartVersion)
                        .addValue("outcome", outcome).addValue("result", resultJson).addValue("createdBy", createdBy)
                        .addValue("createdAt", OffsetDateTime.ofInstant(createdAt, ZoneOffset.UTC)));
    }

    /** The newest calculation of the need, if there is one. */
    public Optional<StoredCalculation> latest(UUID organizationId, UUID cartId) {
        return jdbc.query("select " + COLUMNS + " from calculation where organization_id = :organizationId and cart_id = :cartId "
                + "order by created_at desc, id desc limit 1",
                new MapSqlParameterSource().addValue("organizationId", organizationId).addValue("cartId", cartId),
                CalculationStore::row).stream().findFirst();
    }

    /**
     * What the need shows of its newest calculation, without reading the whole result: {@code itemStatesJson} is the
     * {@code itemStates} the calculation wrote for itself, the version of each item as it was calculated and whether the
     * newest variant covers it.
     */
    public record StoredSummary(UUID id, long cartVersion, String outcome, Instant createdAt, String itemStatesJson) {
    }

    public Optional<StoredSummary> latestSummary(UUID organizationId, UUID cartId) {
        return jdbc.query("select id, cart_version, outcome, created_at, (result -> 'itemStates')::text as item_states "
                + "from calculation where organization_id = :organizationId and cart_id = :cartId "
                + "order by created_at desc, id desc limit 1",
                new MapSqlParameterSource().addValue("organizationId", organizationId).addValue("cartId", cartId),
                (rs, number) -> new StoredSummary(rs.getObject("id", UUID.class), rs.getLong("cart_version"),
                        rs.getString("outcome"), rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                        rs.getString("item_states"))).stream().findFirst();
    }

    /** A calculation by its id, of this need and this organization only. */
    public Optional<StoredCalculation> find(UUID organizationId, UUID cartId, UUID calculationId) {
        return jdbc.query("select " + COLUMNS + " from calculation where id = :id and organization_id = :organizationId "
                + "and cart_id = :cartId",
                new MapSqlParameterSource().addValue("id", calculationId).addValue("organizationId", organizationId)
                        .addValue("cartId", cartId),
                CalculationStore::row).stream().findFirst();
    }

    private static StoredCalculation row(ResultSet rs, int number) throws SQLException {
        return new StoredCalculation(rs.getObject("id", UUID.class), rs.getObject("cart_id", UUID.class),
                rs.getLong("cart_version"), rs.getString("outcome"), rs.getString("result_text"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant());
    }
}
