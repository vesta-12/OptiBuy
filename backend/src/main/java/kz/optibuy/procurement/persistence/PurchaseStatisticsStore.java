package kz.optibuy.procurement.persistence;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Read-only sums over purchases and sub-orders for the statistics of D-40, in SQL (the lines of a sub-order are JSONB, and a
 * period of a year of a big supplier must not be loaded into memory). The days are days of Almaty. Only lines with a known
 * total are summed: an unknown price is not a zero. Callers have made the access check; the supplier or the organization of
 * every query is in its first condition.
 */
@Repository
public class PurchaseStatisticsStore {

    private static final String ALMATY = "Asia/Almaty";

    /** The sum of the lines of a sub-order {@code alias} that have a total; null when no line has one. */
    private static String knownLines(String alias) {
        return "(select sum((l -> 'lineTotal' ->> 'amount')::numeric) from jsonb_array_elements(" + alias
                + ".lines) l where l -> 'lineTotal' ->> 'currency' = 'KZT')";
    }

    /** What a sub-order cost as far as it is known: its lines with a total, and a delivery that has a known cost. */
    private static final String SPENT = "(coalesce(greatest(coalesce(" + knownLines("s") + ", 0), "
            + "coalesce(s.goods_total_amount, 0)), 0) + coalesce(case when s.delivery ->> 'kind' = 'KNOWN' "
            + "then (s.delivery -> 'cost' ->> 'amount')::numeric end, 0))";

    public record Totals(long orders, long confirmed, long cafes, long newCafes, BigDecimal revenue, long ordersWithRevenue) {
    }

    public record DayRow(LocalDate day, long orders) {
    }

    public record OfferRow(UUID offerId, String name, String brand, long orders, BigDecimal quantity, String unit, BigDecimal revenue) {
    }

    public record PairRow(UUID a, String aName, UUID b, String bName, long together) {
    }

    public record YearTotals(long purchases, long subOrders, long suppliers, BigDecimal spent, long pickups, BigDecimal medianMinutes) {
    }

    public record ProductRow(UUID productId, String name, String brand, long times) {
    }

    public record SupplierRow(UUID supplierId, String name, long subOrders, BigDecimal spent) {
    }

    public record MonthRow(int month, long purchases, BigDecimal spent) {
    }

    private final NamedParameterJdbcTemplate jdbc;

    PurchaseStatisticsStore(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static OffsetDateTime utc(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static MapSqlParameterSource supplierPeriod(UUID supplierId, Instant from, Instant to) {
        return new MapSqlParameterSource().addValue("supplier", supplierId).addValue("from", utc(from)).addValue("to", utc(to));
    }

    private static MapSqlParameterSource organizationPeriod(UUID organizationId, Instant from, Instant to) {
        return new MapSqlParameterSource().addValue("org", organizationId).addValue("from", utc(from)).addValue("to", utc(to));
    }

    // ------------------------------------------------------------------------------------------ a supplier

    public Totals supplierTotals(UUID supplierId, Instant from, Instant to) {
        return jdbc.queryForObject("select count(*) as orders, "
                + "count(*) filter (where s.status = 'CONFIRMED_BY_USER') as confirmed, "
                + "count(distinct p.organization_id) as cafes, "
                + "count(distinct p.organization_id) filter (where not exists (select 1 from sub_order e join purchase pe on pe.id = e.purchase_id "
                + "  where e.supplier_id = :supplier and pe.organization_id = p.organization_id and e.created_at < :from)) as new_cafes, "
                + "coalesce(sum(" + knownLines("s") + "), 0) as revenue, "
                + "count(*) filter (where " + knownLines("s") + " is not null) as with_revenue "
                + "from sub_order s join purchase p on p.id = s.purchase_id "
                + "where s.supplier_id = :supplier and s.created_at >= :from and s.created_at < :to", supplierPeriod(supplierId, from, to),
                (rs, n) -> new Totals(rs.getLong("orders"), rs.getLong("confirmed"), rs.getLong("cafes"), rs.getLong("new_cafes"),
                        rs.getBigDecimal("revenue"), rs.getLong("with_revenue")));
    }

    public List<DayRow> supplierOrdersByDay(UUID supplierId, Instant from, Instant to) {
        return jdbc.query("select (s.created_at at time zone '" + ALMATY + "')::date as day, count(*) as orders from sub_order s "
                + "where s.supplier_id = :supplier and s.created_at >= :from and s.created_at < :to group by 1 order by 1",
                supplierPeriod(supplierId, from, to), (rs, n) -> new DayRow(rs.getObject("day", LocalDate.class), rs.getLong("orders")));
    }

    public List<OfferRow> supplierTopOffers(UUID supplierId, Instant from, Instant to, int limit) {
        MapSqlParameterSource params = supplierPeriod(supplierId, from, to).addValue("limit", limit);
        return jdbc.query("select l ->> 'offerId' as offer_id, count(distinct s.id) as orders, "
                + "sum((l ->> 'quantity')::numeric) as quantity, "
                + "(array_agg(l ->> 'name' order by s.created_at desc))[1] as name, "
                + "(array_agg(l ->> 'brand' order by s.created_at desc))[1] as brand, "
                + "(array_agg(l -> 'saleUnit' ->> 'label' order by s.created_at desc))[1] as unit, "
                + "sum((l -> 'lineTotal' ->> 'amount')::numeric) filter (where l -> 'lineTotal' ->> 'currency' = 'KZT') as revenue "
                + "from sub_order s cross join lateral jsonb_array_elements(s.lines) l "
                + "where s.supplier_id = :supplier and s.created_at >= :from and s.created_at < :to and l ->> 'offerId' is not null "
                + "group by 1 order by orders desc, quantity desc, name, offer_id limit :limit", params,
                (rs, n) -> new OfferRow(UUID.fromString(rs.getString("offer_id")), rs.getString("name"), rs.getString("brand"),
                        rs.getLong("orders"), rs.getBigDecimal("quantity"), rs.getString("unit"), rs.getBigDecimal("revenue")));
    }

    public List<PairRow> supplierPairs(UUID supplierId, Instant from, Instant to, int minimum, int limit) {
        MapSqlParameterSource params = supplierPeriod(supplierId, from, to).addValue("minimum", minimum).addValue("limit", limit);
        return jdbc.query("with lines as (select s.id as sub_id, l ->> 'offerId' as offer_id, l ->> 'name' as name "
                + "from sub_order s cross join lateral jsonb_array_elements(s.lines) l "
                + "where s.supplier_id = :supplier and s.created_at >= :from and s.created_at < :to and l ->> 'offerId' is not null) "
                + "select a.offer_id as a_id, max(a.name) as a_name, b.offer_id as b_id, max(b.name) as b_name, count(distinct a.sub_id) as together "
                + "from lines a join lines b on b.sub_id = a.sub_id and a.offer_id < b.offer_id "
                + "group by a.offer_id, b.offer_id having count(distinct a.sub_id) >= :minimum "
                + "order by together desc, a_name, b_name, a.offer_id, b.offer_id limit :limit", params,
                (rs, n) -> new PairRow(UUID.fromString(rs.getString("a_id")), rs.getString("a_name"),
                        UUID.fromString(rs.getString("b_id")), rs.getString("b_name"), rs.getLong("together")));
    }

    // ------------------------------------------------------------------------------------------ a cafe

    public YearTotals yearTotals(UUID organizationId, Instant from, Instant to) {
        return jdbc.queryForObject("select "
                + "(select count(*) from purchase p where p.organization_id = :org and p.created_at >= :from and p.created_at < :to) as purchases, "
                + "count(s.id) as sub_orders, count(distinct s.supplier_id) as suppliers, coalesce(sum(" + SPENT + "), 0) as spent, "
                + "count(s.id) filter (where s.fulfillment = 'PICKUP') as pickups, "
                + "(select (percentile_cont(0.5) within group (order by extract(epoch from p.created_at - p.cart_started_at) / 60.0))::numeric "
                + "  from purchase p where p.organization_id = :org and p.created_at >= :from and p.created_at < :to "
                + "  and p.cart_started_at is not null) as median_minutes "
                + "from sub_order s join purchase p on p.id = s.purchase_id "
                + "where p.organization_id = :org and p.created_at >= :from and p.created_at < :to",
                organizationPeriod(organizationId, from, to),
                (rs, n) -> new YearTotals(rs.getLong("purchases"), rs.getLong("sub_orders"), rs.getLong("suppliers"),
                        rs.getBigDecimal("spent"), rs.getLong("pickups"), rs.getBigDecimal("median_minutes")));
    }

    public List<ProductRow> topProducts(UUID organizationId, Instant from, Instant to, int limit) {
        MapSqlParameterSource params = organizationPeriod(organizationId, from, to).addValue("limit", limit);
        return jdbc.query("select l ->> 'productId' as product_id, "
                + "(array_agg(l ->> 'name' order by p.created_at desc))[1] as name, "
                + "(array_agg(l ->> 'brand' order by p.created_at desc))[1] as brand, count(distinct p.id) as times "
                + "from sub_order s join purchase p on p.id = s.purchase_id cross join lateral jsonb_array_elements(s.lines) l "
                + "where p.organization_id = :org and p.created_at >= :from and p.created_at < :to and l ->> 'offerId' is not null "
                // a line of a product of the catalog counts by the product, a custom line by its name
                + "group by coalesce(l ->> 'productId', 'name:' || lower(l ->> 'name')), l ->> 'productId' "
                + "order by times desc, name limit :limit", params,
                (rs, n) -> new ProductRow(rs.getString("product_id") == null ? null : UUID.fromString(rs.getString("product_id")),
                        rs.getString("name"), rs.getString("brand"), rs.getLong("times")));
    }

    public List<SupplierRow> topSuppliers(UUID organizationId, Instant from, Instant to, int limit) {
        MapSqlParameterSource params = organizationPeriod(organizationId, from, to).addValue("limit", limit);
        return jdbc.query("select s.supplier_id, (array_agg(s.supplier_snapshot -> 'supplier' ->> 'name' order by p.created_at desc))[1] as name, "
                + "count(*) as sub_orders, coalesce(sum(" + SPENT + "), 0) as spent "
                + "from sub_order s join purchase p on p.id = s.purchase_id "
                + "where p.organization_id = :org and p.created_at >= :from and p.created_at < :to "
                + "group by s.supplier_id order by sub_orders desc, spent desc, name, s.supplier_id limit :limit", params,
                (rs, n) -> new SupplierRow(rs.getObject("supplier_id", UUID.class), rs.getString("name"), rs.getLong("sub_orders"),
                        rs.getBigDecimal("spent")));
    }

    public List<MonthRow> byMonth(UUID organizationId, Instant from, Instant to) {
        return jdbc.query("select extract(month from p.created_at at time zone '" + ALMATY + "')::int as month, "
                + "count(distinct p.id) as purchases, coalesce(sum(" + SPENT + "), 0) as spent "
                + "from purchase p left join sub_order s on s.purchase_id = p.id "
                + "where p.organization_id = :org and p.created_at >= :from and p.created_at < :to group by 1 order by 1",
                organizationPeriod(organizationId, from, to),
                (rs, n) -> new MonthRow(rs.getInt("month"), rs.getLong("purchases"), rs.getBigDecimal("spent")));
    }
}
