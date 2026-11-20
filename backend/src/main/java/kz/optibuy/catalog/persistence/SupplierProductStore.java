package kz.optibuy.catalog.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import tools.jackson.databind.json.JsonMapper;

import kz.optibuy.shared.measure.MeasureUnit;

/**
 * What the supplier's cabinet does with products (D-32): looks for a product to put an offer on, and makes a new one when
 * there is none. Read and written in SQL, like the rest of the product columns that the entity does not carry.
 */
@Repository
public class SupplierProductStore {

    /** How close a word of the query has to be to a word of the product to count as a typo of it. */
    private static final double TYPO_THRESHOLD = 0.3;

    /** A product to choose in the search of the cabinet; the texts are the Russian and the Kazakh name as stored. */
    public record Pick(UUID id, String nameRu, String nameKk, String brand, UUID categoryId, MeasureUnit baseUnit,
            String imageUrl, String reviewStatus) {
    }

    /** What a new product is made of; every text is already checked. {@code attributes} is stored as {@code [{"key","value"}]}. */
    public record NewProduct(UUID id, UUID categoryId, String nameRu, String nameKk, String brand, MeasureUnit baseUnit,
            String descriptionRu, String descriptionKk, String imageUrl, List<Product.StoredAttribute> attributes,
            UUID supplierId, UUID userId, Instant now) {
    }

    private final NamedParameterJdbcTemplate jdbc;
    private final JsonMapper json;

    SupplierProductStore(NamedParameterJdbcTemplate jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /**
     * The products a supplier may put an offer on: verified ones and its own that nobody has checked yet; never an archived
     * one, never another supplier's unchecked one (U-05). {@code text} is lower case with ё as е. The ones that contain the
     * text come first, then the ones that only look like it.
     */
    public List<Pick> search(UUID supplierId, String text, UUID categoryId, int limit) {
        MapSqlParameterSource params = new MapSqlParameterSource("supplierId", supplierId).addValue("q", text)
                .addValue("pattern", "%" + text.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%")
                .addValue("threshold", TYPO_THRESHOLD).addValue("limit", limit);
        String category = "";
        if (categoryId != null) {
            params.addValue("categoryId", categoryId);
            category = " and p.category_id = :categoryId";
        }
        return jdbc.query("""
                select p.id, p.name_ru, p.name_kk, p.brand, p.category_id, p.base_unit, p.image_url, p.review_status
                from product p
                where not p.archived
                  and (p.review_status = 'VERIFIED' or p.created_by_supplier_id = :supplierId)
                  and (p.search_text ilike :pattern escape '!' or word_similarity(:q, p.search_text) > :threshold)""" + category + """

                order by case when p.search_text ilike :pattern escape '!' then 0 else 1 end,
                         word_similarity(:q, p.search_text) desc, p.name_ru asc, p.id asc
                limit :limit""", params, SupplierProductStore::pick);
    }

    /** {@code ProductNames.key} in SQL: lower case, ё as е, no quotes, spaces collapsed, a missing value is empty. */
    private static String key(String column) {
        return "btrim(regexp_replace(translate(lower(coalesce(" + column + ", '')), 'ё«»\"''“”„‘’`', 'е'), '\\s+', ' ', 'g'))";
    }

    /**
     * D-34: a live product of the category with the same name and the same brand ({@code nameKey} and {@code brandKey} are
     * {@code ProductNames.key}), among those this supplier may use: verified ones and its own. The verified one comes first.
     */
    public Optional<UUID> findDuplicate(UUID supplierId, UUID categoryId, String nameKey, String brandKey) {
        return jdbc.query("select p.id from product p where not p.archived and p.category_id = :categoryId"
                + " and (p.review_status = 'VERIFIED' or p.created_by_supplier_id = :supplierId)"
                + " and " + key("p.name_ru") + " = :name and " + key("p.brand") + " = :brand"
                + " order by (p.review_status = 'VERIFIED') desc, p.created_at asc, p.id asc limit 1",
                new MapSqlParameterSource("supplierId", supplierId).addValue("categoryId", categoryId)
                        .addValue("name", nameKey).addValue("brand", brandKey),
                (rs, number) -> rs.getObject("id", UUID.class)).stream().findFirst();
    }

    /** {@code UNREVIEWED}, made by this supplier: nobody else sees it until an operator decides. */
    public void insert(NewProduct product) {
        MapSqlParameterSource params = new MapSqlParameterSource("id", product.id()).addValue("category", product.categoryId())
                .addValue("nameRu", product.nameRu()).addValue("nameKk", product.nameKk()).addValue("brand", product.brand())
                .addValue("unit", product.baseUnit().name()).addValue("descriptionRu", product.descriptionRu())
                .addValue("descriptionKk", product.descriptionKk()).addValue("imageUrl", product.imageUrl())
                .addValue("attributes", json.writeValueAsString(product.attributes())).addValue("supplier", product.supplierId())
                .addValue("user", product.userId()).addValue("now", product.now().atOffset(ZoneOffset.UTC));
        jdbc.update("""
                insert into product (id, category_id, name_ru, name_kk, brand, base_unit, description_ru, description_kk,
                                     image_url, attributes, review_status, created_by_supplier_id, created_by_user_id,
                                     is_demo, archived, created_at, updated_at, version)
                values (:id, :category, :nameRu, :nameKk, :brand, :unit, :descriptionRu, :descriptionKk, :imageUrl,
                        cast(:attributes as jsonb), 'UNREVIEWED', :supplier, :user, false, false, :now, :now, 0)""", params);
    }

    private static Pick pick(ResultSet rs, int number) throws SQLException {
        return new Pick(rs.getObject("id", UUID.class), rs.getString("name_ru"), rs.getString("name_kk"), rs.getString("brand"),
                rs.getObject("category_id", UUID.class), MeasureUnit.valueOf(rs.getString("base_unit")),
                rs.getString("image_url"), rs.getString("review_status"));
    }
}
