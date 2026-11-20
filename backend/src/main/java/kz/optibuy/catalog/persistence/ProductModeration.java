package kz.optibuy.catalog.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import kz.optibuy.shared.measure.MeasureUnit;

/**
 * The products as the operator sees them and the three things the operator does to a product that a supplier made:
 * look for it, verify it, merge it into another one (D-32). Read and written in SQL: the product entity is read-only and
 * does not carry the columns of the moderation. Every method that writes is called inside the transaction of the service.
 */
@Repository
public class ProductModeration {

    /** The ways a list can be sorted: the name an API client uses, and the SQL it stands for. */
    private static final Map<String, String> ORDER_BY = Map.of("name", "p.name_ru", "createdAt", "p.created_at",
            "updatedAt", "p.updated_at", "offersCount", "offers_count", "id", "p.id");

    private static final String SELECT = """
            select p.id, p.category_id, p.name_ru, p.name_kk, p.brand, p.synonyms, p.base_unit, p.description_ru,
                   p.description_kk, p.image_url, cast(p.attributes as text) as attributes_json, p.review_status,
                   p.created_by_supplier_id, s.organization_id as supplier_organization_id, p.is_demo, p.archived,
                   p.reviewed_at, p.reviewed_by_user_id, p.merged_into_product_id,
                   (select count(*) from offer o where o.product_id = p.id and o.status <> 'ARCHIVED') as offers_count,
                   p.version, p.created_at, p.updated_at, p.created_by_user_id, p.updated_by_user_id
            from product p left join supplier s on s.id = p.created_by_supplier_id""";

    /** A product as stored, with who made it and how many live offers are bound to it. {@code attributesJson} is left as text. */
    public record Row(UUID id, UUID categoryId, String nameRu, String nameKk, String brand, String synonyms,
            MeasureUnit baseUnit, String descriptionRu, String descriptionKk, String imageUrl, String attributesJson,
            String reviewStatus, UUID createdBySupplierId, UUID supplierOrganizationId, boolean demo, boolean archived,
            Instant reviewedAt, UUID reviewedBy, UUID mergedIntoProductId, long offersCount, long version,
            Instant createdAt, Instant updatedAt, UUID createdBy, UUID updatedBy) {
    }

    /** {@code text} is lower case with ё as е, or {@code null}; {@code originKind} is {@code OPERATOR}, {@code SUPPLIER} or {@code null}. */
    public record Filter(String text, UUID categoryId, String reviewStatus, String originKind, boolean archived) {
    }

    public record Found(List<Row> rows, long total) {
    }

    private final NamedParameterJdbcTemplate jdbc;

    ProductModeration(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Found find(Filter filter, Sort sort, int size, long offset) {
        MapSqlParameterSource params = new MapSqlParameterSource("archived", filter.archived());
        StringBuilder where = new StringBuilder("p.archived = :archived");
        if (filter.text() != null) {
            params.addValue("pattern", "%" + filter.text().replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%");
            where.append(" and p.search_text like :pattern escape '!'");
        }
        if (filter.categoryId() != null) {
            params.addValue("categoryId", filter.categoryId());
            where.append(" and p.category_id = :categoryId");
        }
        if (filter.reviewStatus() != null) {
            params.addValue("reviewStatus", filter.reviewStatus());
            where.append(" and p.review_status = :reviewStatus");
        }
        if ("SUPPLIER".equals(filter.originKind())) {
            where.append(" and p.created_by_supplier_id is not null");
        } else if ("OPERATOR".equals(filter.originKind())) {
            where.append(" and p.created_by_supplier_id is null");
        }
        Long total = jdbc.queryForObject("select count(*) from product p where " + where, params, Long.class);
        params.addValue("limit", size);
        params.addValue("offset", offset);
        List<Row> rows = jdbc.query(SELECT + " where " + where + " order by " + orderBy(sort) + " limit :limit offset :offset",
                params, ProductModeration::row);
        return new Found(rows, total == null ? 0 : total);
    }

    public Optional<Row> find(UUID id) {
        return jdbc.query(SELECT + " where p.id = :id", new MapSqlParameterSource("id", id), ProductModeration::row)
                .stream().findFirst();
    }

    /** The products among the ids, locked in the order of their ids, so that two merges cannot wait for each other. */
    public List<Row> lock(Collection<UUID> ids) {
        return jdbc.query(SELECT + " where p.id in (:ids) order by p.id for update of p", new MapSqlParameterSource("ids", ids),
                ProductModeration::row);
    }

    /** {@code VERIFIED}, with who and when; the version moves. */
    public void verify(UUID id, UUID operator, Instant now) {
        jdbc.update("""
                update product set review_status = 'VERIFIED', reviewed_at = :now, reviewed_by_user_id = :operator,
                       updated_at = :now, updated_by_user_id = :operator, version = version + 1
                where id = :id""", new MapSqlParameterSource("id", id).addValue("operator", operator).addValue("now", utc(now)));
    }

    /**
     * Moves every offer of {@code from} (archived ones too: they are history) to {@code to}. The match of an offer is kept:
     * it was the same thing to its supplier, and the operator has just said that the two products are one. The brand of the
     * offers becomes the brand of the target (D-34); the products have the same brand by key, the spelling may differ.
     *
     * @return how many offers moved
     */
    public int moveOffers(UUID from, UUID to, String brand, Instant now) {
        return jdbc.update("""
                update offer set product_id = :to, brand = :brand, updated_at = :now, version = version + 1
                where product_id = :from""", new MapSqlParameterSource("from", from).addValue("to", to).addValue("brand", brand)
                .addValue("now", utc(now)));
    }

    /** The product is archived and points at the one it was merged into; the version moves. */
    public void archiveMerged(UUID id, UUID into, UUID operator, Instant now) {
        jdbc.update("""
                update product set archived = true, merged_into_product_id = :into, updated_at = :now,
                       updated_by_user_id = :operator, version = version + 1
                where id = :id""", new MapSqlParameterSource("id", id).addValue("into", into).addValue("operator", operator)
                .addValue("now", utc(now)));
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(java.time.ZoneOffset.UTC);
    }

    private static String orderBy(Sort sort) {
        List<String> parts = new ArrayList<>();
        for (Sort.Order order : sort) {
            String column = ORDER_BY.get(order.getProperty());
            if (column != null) {
                parts.add(column + (order.isDescending() ? " desc" : " asc"));
            }
        }
        if (parts.stream().noneMatch(part -> part.startsWith("p.id"))) {
            parts.add("p.id asc");
        }
        return String.join(", ", parts);
    }

    private static Row row(ResultSet rs, int number) throws SQLException {
        return new Row(rs.getObject("id", UUID.class), rs.getObject("category_id", UUID.class), rs.getString("name_ru"),
                rs.getString("name_kk"), rs.getString("brand"), rs.getString("synonyms"),
                MeasureUnit.valueOf(rs.getString("base_unit")), rs.getString("description_ru"), rs.getString("description_kk"),
                rs.getString("image_url"), rs.getString("attributes_json"), rs.getString("review_status"),
                rs.getObject("created_by_supplier_id", UUID.class), rs.getObject("supplier_organization_id", UUID.class),
                rs.getBoolean("is_demo"), rs.getBoolean("archived"), instant(rs, "reviewed_at"),
                rs.getObject("reviewed_by_user_id", UUID.class), rs.getObject("merged_into_product_id", UUID.class),
                rs.getLong("offers_count"), rs.getLong("version"), instant(rs, "created_at"), instant(rs, "updated_at"),
                rs.getObject("created_by_user_id", UUID.class), rs.getObject("updated_by_user_id", UUID.class));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
