package kz.optibuy.catalog.persistence;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import kz.optibuy.shared.measure.MeasureUnit;
import kz.optibuy.staff.PlatformSettings;

import tools.jackson.databind.json.JsonMapper;

/**
 * The search of the product list in SQL: text search, filters and the visibility rule that decides which products a
 * café may see at all. It returns the ids of one page and the total; the caller loads the rows.
 * <p>
 * Visible to cafés: not archived and {@code VERIFIED} (D-32: a product that a supplier made stays hidden until an operator
 * verifies or merges it). A product that is hidden is simply not found, so a lookup of one product by id
 * ({@link ProductFilter#productId()}) answers "not found" for it as for a missing one.
 */
@Repository
public class ProductSearch {

    /** How close a word of the query has to be to a word of the product to count as a typo of it. */
    private static final double TYPO_THRESHOLD = 0.3;

    private final NamedParameterJdbcTemplate jdbc;
    private final JsonMapper json;
    private final PlatformSettings settings;

    ProductSearch(NamedParameterJdbcTemplate jdbc, JsonMapper json, PlatformSettings settings) {
        this.jdbc = jdbc;
        this.json = json;
        this.settings = settings;
    }

    /**
     * D-42: with the test data switched off, a test product is shown only when a supplier that cafés may see (the caller's
     * published, not test, suppliers) has a visible offer on it. {@code null} when the test data is shown.
     */
    private String demoProductsRule(MapSqlParameterSource params, UUID organizationId, Set<UUID> suppliers) {
        if (settings.showDemoData()) {
            return null;
        }
        return "(not p.is_demo or " + (suppliers.isEmpty() ? "false" : visibleOfferExists(params, organizationId, suppliers)) + ")";
    }

    public enum Order { RELEVANCE, NAME_ASC, NAME_DESC }

    /**
     * @param publishedSuppliers suppliers whose profile is published, from {@code SupplierDirectory}: only their offers count
     * @param productId one product only, or {@code null}
     * @param query the text as the user typed it, or {@code null}
     * @param brands any of these brands, case-insensitive; empty means any
     * @param attributes characteristics to match: the values of one key are alternatives, different keys all apply
     * @param kazakhNames sort by the Kazakh name where there is one
     */
    public record ProductFilter(UUID organizationId, Set<UUID> publishedSuppliers, UUID productId, String query,
            UUID categoryId, List<String> brands, Map<String, List<String>> attributes, boolean onlyWithOffers,
            Order order, boolean kazakhNames) {
    }

    /** One page of product ids in the order asked for, and how many products match in all. */
    public record Found(List<UUID> ids, long total) {
    }

    public Found find(ProductFilter filter, Pageable page) {
        MapSqlParameterSource params = new MapSqlParameterSource();
        String where = where(filter, params);
        Long total = jdbc.queryForObject("select count(*) from product p where " + where, params, Long.class);

        params.addValue("limit", page.getPageSize());
        params.addValue("offset", page.getOffset());
        List<UUID> ids = jdbc.query(
                "select p.id from product p where " + where + " order by " + orderBy(filter) + " limit :limit offset :offset",
                params, (row, number) -> row.getObject("id", UUID.class));
        return new Found(ids, total == null ? 0 : total);
    }

    /**
     * D-35: the ids of the products that may be similar to one: visible to cafes, of the same category and base unit, not the
     * product itself, with an offer from one of these suppliers (the caller has taken out those the cafe blocked). The caller
     * compares the names.
     */
    public List<UUID> similarCandidates(UUID organizationId, Set<UUID> suppliers, UUID categoryId, MeasureUnit baseUnit,
            UUID excludedProductId) {
        if (suppliers.isEmpty()) {
            return List.of();
        }
        MapSqlParameterSource params = new MapSqlParameterSource().addValue("categoryId", categoryId)
                .addValue("baseUnit", baseUnit.name()).addValue("excluded", excludedProductId);
        String demoRule = demoProductsRule(params, organizationId, suppliers);
        return jdbc.query("select p.id from product p where not p.archived and p.review_status = 'VERIFIED'"
                + " and p.category_id = :categoryId and p.base_unit = :baseUnit and p.id <> :excluded and "
                + visibleOfferExists(params, organizationId, suppliers) + (demoRule == null ? "" : " and " + demoRule)
                + " order by p.id", params,
                (row, number) -> row.getObject("id", UUID.class));
    }

    private String where(ProductFilter filter, MapSqlParameterSource params) {
        List<String> conditions = new ArrayList<>();
        conditions.add("not p.archived");
        conditions.add("p.review_status = 'VERIFIED'");
        String demoRule = demoProductsRule(params, filter.organizationId(), filter.publishedSuppliers());
        if (demoRule != null) {
            conditions.add(demoRule);
        }
        if (filter.productId() != null) {
            params.addValue("productId", filter.productId());
            conditions.add("p.id = :productId");
        }
        if (filter.query() != null) {
            params.addValue("q", filter.query());
            params.addValue("pattern", "%" + escapeLike(filter.query()) + "%");
            params.addValue("threshold", TYPO_THRESHOLD);
            conditions.add("(p.search_text ilike :pattern escape '!' or word_similarity(:q, p.search_text) > :threshold)");
        }
        if (filter.categoryId() != null) {
            params.addValue("categoryId", filter.categoryId());
            conditions.add("p.category_id = :categoryId");
        }
        if (!filter.brands().isEmpty()) {
            List<String> names = new ArrayList<>();
            for (int i = 0; i < filter.brands().size(); i++) {
                params.addValue("brand" + i, filter.brands().get(i));
                names.add("lower(:brand" + i + ")");
            }
            conditions.add("lower(p.brand) in (" + String.join(", ", names) + ")");
        }
        int index = 0;
        for (Map.Entry<String, List<String>> attribute : filter.attributes().entrySet()) {
            List<String> alternatives = new ArrayList<>();
            for (String value : attribute.getValue()) {
                params.addValue("attribute" + index, containment(attribute.getKey(), value));
                alternatives.add("p.attributes @> cast(:attribute" + index + " as jsonb)");
                index++;
            }
            conditions.add("(" + String.join(" or ", alternatives) + ")");
        }
        if (filter.onlyWithOffers()) {
            conditions.add(filter.publishedSuppliers().isEmpty() ? "false"
                    : visibleOfferExists(params, filter.organizationId(), filter.publishedSuppliers()));
        }
        return String.join(" and ", conditions);
    }

    /** The same rule as {@code OfferRepository.findVisible}: published, from a published supplier, public or this café's own. */
    private static String visibleOfferExists(MapSqlParameterSource params, UUID organizationId, Set<UUID> suppliers) {
        params.addValue("organizationId", organizationId);
        params.addValue("published", suppliers);
        return """
                exists (select 1 from offer o where o.product_id = p.id and o.status = 'PUBLISHED'
                  and o.supplier_id in (:published)
                  and (o.visibility = 'PUBLIC' or o.private_for_organization_id = :organizationId))""";
    }

    private static String orderBy(ProductFilter filter) {
        String name = filter.kazakhNames() ? "coalesce(nullif(p.name_kk, ''), p.name_ru)" : "p.name_ru";
        return switch (filter.order()) {
            case RELEVANCE -> "case when p.search_text ilike :pattern escape '!' then 0 else 1 end, "
                    + "word_similarity(:q, p.search_text) desc, " + name + " asc, p.id asc";
            case NAME_ASC -> name + " asc, p.id asc";
            case NAME_DESC -> name + " desc, p.id asc";
        };
    }

    /** {@code %} and {@code _} in what a user typed are letters, not wildcards. */
    private static String escapeLike(String text) {
        return text.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    private String containment(String key, String value) {
        return json.writeValueAsString(List.of(Map.of("key", key, "value", value)));
    }
}
