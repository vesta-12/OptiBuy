package kz.optibuy.catalog.persistence;

import java.sql.ResultSet;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * What an offer needs to know about the product it is bound to: that it exists and is not archived, whether an
 * operator has checked it and which supplier created it (U-05). Read in SQL: the product entity is read-only and
 * does not carry these columns.
 */
@Repository
public class OfferProducts {

    /** {@code createdBySupplierId} is {@code null} for a product of the common catalog; {@code brand} is the brand of the product (D-34). */
    public record Bound(UUID id, boolean reviewed, UUID createdBySupplierId, String brand) {
    }

    private final NamedParameterJdbcTemplate jdbc;

    OfferProducts(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Empty for a product that does not exist or is archived. */
    public Optional<Bound> find(UUID productId) {
        List<Bound> found = jdbc.query("select id, review_status, created_by_supplier_id, brand from product "
                + "where id = :id and not archived", new MapSqlParameterSource("id", productId),
                (row, number) -> new Bound(row.getObject("id", UUID.class), "VERIFIED".equals(row.getString("review_status")),
                        row.getObject("created_by_supplier_id", UUID.class), row.getString("brand")));
        return found.stream().findFirst();
    }

    /** The review status of the products that exist, by id ({@code VERIFIED} or {@code UNREVIEWED}); archived ones too. */
    public Map<UUID, String> reviewStatuses(Collection<UUID> productIds) {
        Map<UUID, String> statuses = new HashMap<>();
        if (!productIds.isEmpty()) {
            jdbc.query("select id, review_status from product where id in (:ids)", new MapSqlParameterSource("ids", productIds),
                    (ResultSet row) -> {
                        statuses.put(row.getObject("id", UUID.class), row.getString("review_status"));
                    });
        }
        return statuses;
    }
}
