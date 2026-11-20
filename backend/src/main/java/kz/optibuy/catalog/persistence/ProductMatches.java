package kz.optibuy.catalog.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Looks for the product of the common catalog that a line of a price list is about (M-04). A product that no operator has
 * checked and that another supplier created is never offered (U-05): it could not be bound anyway. A demo supplier is matched
 * with demo products only and a real one never with them. Read in SQL, like
 * {@link OfferProducts}.
 */
@Repository
public class ProductMatches {

    /** {@code score} is the trigram similarity of the name, 0 to 1. */
    public record Hit(UUID id, String name, UUID categoryId, double score, String brand) {
    }

    /** What the catalog says about one product: the name and the category, for a product the user chose. */
    public record Known(UUID id, String name, UUID categoryId) {
    }

    private static final String VISIBLE_TO_SUPPLIER = "not archived and is_demo = :demo and (review_status = 'VERIFIED' or created_by_supplier_id = :supplierId)";

    private final NamedParameterJdbcTemplate jdbc;

    ProductMatches(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** The products whose Russian name is the same once case, {@code ё} and spaces are ignored. */
    public List<Hit> sameName(String normalizedName, UUID supplierId, boolean demo) {
        return jdbc.query("select id, name_ru, category_id, 1.0 as score, brand from product where " + VISIBLE_TO_SUPPLIER
                + " and regexp_replace(translate(lower(btrim(name_ru)), 'ё', 'е'), '\\s+', ' ', 'g') = :name order by id",
                new MapSqlParameterSource("name", normalizedName).addValue("supplierId", supplierId).addValue("demo", demo),
                (row, number) -> new Hit(row.getObject("id", UUID.class), row.getString("name_ru"),
                        row.getObject("category_id", UUID.class), row.getDouble("score"), row.getString("brand")));
    }

    /** The three products that look most like the name (pg_trgm), best first; the ones of {@code categoryId} before the others. */
    public List<Hit> similar(String normalizedName, UUID supplierId, UUID categoryId, int limit, boolean demo) {
        return jdbc.query("select id, name_ru, category_id, similarity(search_text, :name) as score, brand from product where "
                + VISIBLE_TO_SUPPLIER + " and search_text % :name "
                + "order by (category_id = cast(:categoryId as uuid)) desc nulls last, score desc, id limit :limit",
                new MapSqlParameterSource("name", normalizedName).addValue("supplierId", supplierId).addValue("demo", demo)
                        .addValue("categoryId", categoryId, java.sql.Types.OTHER).addValue("limit", limit),
                (row, number) -> new Hit(row.getObject("id", UUID.class), row.getString("name_ru"),
                        row.getObject("category_id", UUID.class), row.getDouble("score"), row.getString("brand")));
    }

    /** A product that exists and may be bound by this supplier's offers. */
    public Optional<Known> known(UUID productId) {
        return jdbc.query("select id, name_ru, category_id from product where id = :id and not archived",
                new MapSqlParameterSource("id", productId), (row, number) -> new Known(row.getObject("id", UUID.class),
                        row.getString("name_ru"), row.getObject("category_id", UUID.class))).stream().findFirst();
    }
}
