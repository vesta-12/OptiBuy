package kz.optibuy.catalog.persistence;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import kz.optibuy.shared.api.InvalidValueException;
import kz.optibuy.shared.measure.DataSource;
import kz.optibuy.shared.measure.MeasureUnit;
import kz.optibuy.shared.measure.PackKind;
import kz.optibuy.shared.measure.PackSpec;
import kz.optibuy.shared.measure.Price;
import kz.optibuy.shared.measure.PriceBasis;
import kz.optibuy.shared.measure.Quantity;
import kz.optibuy.shared.money.Money;

/**
 * What a café reads about offers, in SQL (M-03). It is read-only and has its own mapping, so the offer entity of the
 * supplier's cabinet can change without touching the café's view.
 * <p>
 * One rule decides what a café sees ({@link Scope}): the offer is published, its supplier's profile is published,
 * it is public or from the private price list of this very café (T-05), and the product it is bound to (if any) is
 * itself visible to cafés: not archived and {@code VERIFIED}. A product that a supplier made stays hidden, with its
 * offers, until an operator verifies or merges it (D-32, replaces D-07 for products). An offer that is not visible is
 * "not found", like a missing one.
 */
@Repository
public class OfferQueries {

    private static final String VISIBLE = """
            o.status = 'PUBLISHED'
            and o.supplier_id in (:published)
            and (o.visibility = 'PUBLIC' or o.private_for_organization_id = :organizationId)
            and (o.product_id is null or exists (select 1 from product pv where pv.id = o.product_id and not pv.archived
                 and pv.review_status = 'VERIFIED'))""";

    private static final String SELECT = """
            select o.*, p.base_unit as product_base_unit, p.category_id as product_category_id,
                   p.image_url as product_image_url, p.brand as product_brand
            from offer o left join product p on p.id = o.product_id""";

    private final NamedParameterJdbcTemplate jdbc;

    OfferQueries(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Whose eyes: the café asking and the suppliers whose profile is published ({@code SupplierDirectory.publishedIds()}).
     * With no published supplier nothing is visible.
     */
    public record Scope(UUID organizationId, Set<UUID> publishedSuppliers) {
    }

    /**
     * An offer as stored. {@code price} has no amount when it is unknown (or finer than a tiyn, which is never
     * rounded into a wrong price). The two JSON columns are left as text for the service to read.
     *
     * @param productBaseUnit the base unit of the product the offer is bound to; {@code null} without a product
     * @param imageUrl the image of the product the offer is bound to; {@code null} without a product or a picture
     * @param categoryId the category the supplier gave the offer, or {@code null}
     * @param productCategoryId the category of the product, or {@code null} without a product
     */
    public record OfferRow(UUID id, UUID supplierId, UUID productId, UUID categoryId, UUID productCategoryId,
            MeasureUnit productBaseUnit, String title, String brand, String imageUrl, String attributesJson, String matchStatus,
            String matchDifferencesJson, PackSpec pack, Price price, String priceStatus, Instant priceUpdatedAt,
            LocalDate priceValidUntil, String availability, Instant availabilityUpdatedAt, String visibility,
            DataSource source, boolean demo, boolean soldByWeight, BigDecimal weightStep, BigDecimal weightMin) {

        /** The category that decides the names of the characteristics. */
        public UUID effectiveCategoryId() {
            return categoryId != null ? categoryId : productCategoryId;
        }
    }

    /** One page of rows and how many there are in all. */
    public record Found(List<OfferRow> rows, long total) {
    }

    /** The visible offers of a product, in no particular order (the caller sorts). */
    public List<OfferRow> ofProduct(Scope scope, UUID productId, boolean includeUnsuitable) {
        if (scope.publishedSuppliers().isEmpty()) {
            return List.of();
        }
        MapSqlParameterSource params = params(scope);
        params.addValue("productId", productId);
        String unsuitable = includeUnsuitable ? "" : " and (o.match_status is null or o.match_status <> 'UNSUITABLE')";
        return jdbc.query(SELECT + " where o.product_id = :productId and " + VISIBLE + unsuitable + " order by o.id",
                params, OfferQueries::row);
    }

    /**
     * M-08: the visible offers bound to one of the products that a calculation may use: the product itself, with an
     * exact match or without a status. Offers that need confirmation, analogs and unsuitable ones are left out: the
     * calculation never relaxes a requirement. In no particular order (the caller sorts).
     */
    public List<OfferRow> ofProductsForCalculation(Scope scope, Collection<UUID> productIds) {
        if (scope.publishedSuppliers().isEmpty() || productIds.isEmpty()) {
            return List.of();
        }
        MapSqlParameterSource params = params(scope);
        params.addValue("productIds", productIds);
        return jdbc.query(SELECT + " where o.product_id in (:productIds) and " + VISIBLE
                + " and (o.match_status is null or o.match_status = 'EXACT') order by o.id", params, OfferQueries::row);
    }

    /** D-33: the visible offers among these ids, whatever their match status (a cart holds exactly what the café chose). */
    public List<OfferRow> byIds(Scope scope, Collection<UUID> offerIds) {
        if (scope.publishedSuppliers().isEmpty() || offerIds.isEmpty()) {
            return List.of();
        }
        MapSqlParameterSource params = params(scope);
        params.addValue("offerIds", offerIds);
        return jdbc.query(SELECT + " where o.id in (:offerIds) and " + VISIBLE + " order by o.id", params, OfferQueries::row);
    }

    /** What a cart still shows of an offer that is not visible any more: id, supplier, product, title, brand. No visibility rule. */
    public record Stub(UUID id, UUID supplierId, UUID productId, String title, String brand) {
    }

    public List<Stub> stubs(Collection<UUID> offerIds) {
        if (offerIds.isEmpty()) {
            return List.of();
        }
        return jdbc.query("select o.id, o.supplier_id, o.product_id, o.title, case when o.product_id is not null then p.brand else o.brand end as brand"
                + " from offer o left join product p on p.id = o.product_id where o.id in (:ids)",
                new MapSqlParameterSource().addValue("ids", offerIds), (rs, n) -> new Stub(rs.getObject("id", UUID.class),
                        rs.getObject("supplier_id", UUID.class), rs.getObject("product_id", UUID.class), rs.getString("title"),
                        blankToNull(rs.getString("brand"))));
    }

    public Optional<OfferRow> find(Scope scope, UUID offerId) {
        if (scope.publishedSuppliers().isEmpty()) {
            return Optional.empty();
        }
        MapSqlParameterSource params = params(scope);
        params.addValue("offerId", offerId);
        return jdbc.query(SELECT + " where o.id = :offerId and " + VISIBLE, params, OfferQueries::row).stream().findFirst();
    }

    /** The visible offers of one supplier by title. {@code text} is lower case with ё as е, or {@code null}. */
    public Found ofSupplier(Scope scope, UUID supplierId, String text, UUID categoryId, Pageable page) {
        if (scope.publishedSuppliers().isEmpty()) {
            return new Found(List.of(), 0);
        }
        MapSqlParameterSource params = params(scope);
        params.addValue("supplierId", supplierId);
        StringBuilder where = new StringBuilder("o.supplier_id = :supplierId and " + VISIBLE);
        if (text != null) {
            params.addValue("pattern", "%" + text.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%");
            where.append(" and (replace(lower(o.title), 'ё', 'е') like :pattern escape '!'"
                    + " or replace(lower(coalesce(o.brand, '')), 'ё', 'е') like :pattern escape '!')");
        }
        if (categoryId != null) {
            params.addValue("categoryId", categoryId);
            where.append(" and coalesce(o.category_id, p.category_id) = :categoryId");
        }
        Long total = jdbc.queryForObject("select count(*) from offer o left join product p on p.id = o.product_id where "
                + where, params, Long.class);
        params.addValue("limit", page.getPageSize());
        params.addValue("offset", page.getOffset());
        List<OfferRow> rows = jdbc.query(SELECT + " where " + where + " order by o.title, o.id limit :limit offset :offset",
                params, OfferQueries::row);
        return new Found(rows, total == null ? 0 : total);
    }

    /** How many visible offers each of the suppliers has; a supplier without any is not in the map. */
    public Map<UUID, Integer> countBySupplier(Scope scope, Collection<UUID> supplierIds) {
        Map<UUID, Integer> counts = new HashMap<>();
        if (scope.publishedSuppliers().isEmpty() || supplierIds.isEmpty()) {
            return counts;
        }
        MapSqlParameterSource params = params(scope);
        params.addValue("supplierIds", supplierIds);
        jdbc.query("select o.supplier_id, count(*) as offers from offer o where o.supplier_id in (:supplierIds) and " + VISIBLE
                + " group by o.supplier_id", params,
                (ResultSet row) -> {
                    counts.put(row.getObject("supplier_id", UUID.class), row.getInt("offers"));
                });
        return counts;
    }

    private static MapSqlParameterSource params(Scope scope) {
        return new MapSqlParameterSource().addValue("published", scope.publishedSuppliers())
                .addValue("organizationId", scope.organizationId());
    }

    private static OfferRow row(ResultSet rs, int number) throws SQLException {
        String baseUnit = rs.getString("product_base_unit");
        PackSpec pack = new PackSpec(PackKind.valueOf(rs.getString("pack_kind")), rs.getInt("pack_inner_count"),
                new Quantity(rs.getBigDecimal("pack_content_value"), MeasureUnit.valueOf(rs.getString("pack_content_unit"))),
                blankToNull(rs.getString("pack_label")));
        return new OfferRow(rs.getObject("id", UUID.class), rs.getObject("supplier_id", UUID.class),
                rs.getObject("product_id", UUID.class), rs.getObject("category_id", UUID.class),
                rs.getObject("product_category_id", UUID.class), baseUnit == null ? null : MeasureUnit.valueOf(baseUnit),
                rs.getString("title"), blankToNull(rs.getString(rs.getObject("product_id") != null ? "product_brand" : "brand")),
                blankToNull(rs.getString("product_image_url")),
                rs.getString("attributes"),
                rs.getString("match_status"), rs.getString("match_differences"), pack, price(rs),
                rs.getString("price_status"), instant(rs, "price_updated_at"),
                rs.getObject("price_valid_until", LocalDate.class), rs.getString("availability"),
                instant(rs, "availability_updated_at"), rs.getString("visibility"), source(rs), rs.getBoolean("is_demo"),
                rs.getBoolean("sold_by_weight"), rs.getBigDecimal("weight_step"), rs.getBigDecimal("weight_min"));
    }

    private static Price price(ResultSet rs) throws SQLException {
        BigDecimal amount = rs.getBigDecimal("price_amount");
        PriceBasis per = PriceBasis.valueOf(rs.getString("price_per"));
        if (amount == null) {
            return Price.unknown(per);
        }
        try {
            return Price.known(Money.of(amount, rs.getString("price_currency")), per);
        } catch (InvalidValueException notRepresentable) {
            return Price.unknown(per);
        }
    }

    private static DataSource source(ResultSet rs) throws SQLException {
        DataSource.Kind kind = DataSource.Kind.valueOf(rs.getString("source_kind"));
        String label = blankToNull(rs.getString("source_label"));
        String url = blankToNull(rs.getString("source_url"));
        try {
            return new DataSource(kind, label, url);
        } catch (InvalidValueException badLink) {
            return new DataSource(kind, label, null);
        }
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text;
    }
}
