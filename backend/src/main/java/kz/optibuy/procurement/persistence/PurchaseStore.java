package kz.optibuy.procurement.persistence;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Purchases, sub-orders and their events (tables {@code purchase}, {@code sub_order}, {@code sub_order_event}, M-09). The
 * snapshots are JSONB read as text; what they mean is {@code procurement.service}'s business. A purchase is looked up by
 * its id <em>and</em> the organization; a sub-order only through its purchase. Events are only ever added.
 */
@Repository
public class PurchaseStore {

    /**
     * {@code plan}: {@code AS_IS}, {@code CHEAPEST}, {@code FEWER_DELIVERIES}, {@code MY_SUPPLIERS}, or {@code LEGACY} (made before D-33 by a calculation). {@code totals}
     * is JSON text ({@code goodsKnown, deliveryKnown, total}; a legacy purchase keeps more in it). The {@code saved*} fields are
     * all set or all null.
     */
    public record PurchaseRow(UUID id, UUID organizationId, UUID cartId, UUID calculationId, UUID variantId, UUID branchId,
            String branchSnapshot, LocalDate desiredDeliveryDate, String variantSnapshot, UUID createdBy, Instant createdAt,
            String plan, String totals, String savedTitle, Instant savedAt, UUID savedBy, String options) {
    }

    public record SubOrderRow(UUID id, UUID purchaseId, UUID supplierId, String supplierSnapshot, String lines,
            BigDecimal goodsTotalAmount, String goodsTotalCurrency, String delivery, String minimumOrder,
            BigDecimal totalAmount, String totalCurrency, String openQuestions, String status, String generatedRequestText,
            String requestText, boolean requestTextEdited, boolean termsChanged, Instant createdAt, Instant updatedAt,
            long version, String fulfillment, String pickupAddress, String deliveryAddress, boolean deliveryAddressChanged) {
    }

    public record EventRow(UUID id, UUID subOrderId, String type, Instant at, UUID byUserId, String comment,
            String previousTerms, String newTerms) {
    }

    /** The filter of the history; empty lists and nulls mean "any". */
    public record Filter(UUID organizationId, UUID branchId, UUID supplierId, List<String> statuses, LocalDate from, LocalDate to,
            boolean savedOnly, String titleText) {
    }

    private static final String PURCHASE_COLUMNS = "p.id, p.organization_id, p.cart_id, p.calculation_id, p.variant_id, p.branch_id, "
            + "p.branch_snapshot::text as branch_snapshot, p.desired_delivery_date, p.variant_snapshot::text as variant_snapshot, "
            + "p.created_by, p.created_at, p.plan, coalesce(p.totals, p.variant_snapshot -> 'totals')::text as totals, "
            + "p.saved_title, p.saved_at, p.saved_by_user_id, p.options::text as options";
    private static final String SUB_COLUMNS = "s.id, s.purchase_id, s.supplier_id, s.supplier_snapshot::text as supplier_snapshot, "
            + "s.lines::text as lines, s.goods_total_amount, s.goods_total_currency, s.delivery::text as delivery, "
            + "s.minimum_order::text as minimum_order, s.total_amount, s.total_currency, s.open_questions::text as open_questions, "
            + "s.status, s.generated_request_text, s.request_text, s.request_text_edited, s.terms_changed, s.created_at, "
            + "s.updated_at, s.version, s.fulfillment, s.pickup_address, "
            // D-39: a sub-order of a purchase from before it was delivered to the address of the branch: that is the snapshot of the purchase
            + "coalesce(s.delivery_address, case when s.fulfillment = 'DELIVERY' then (select p.branch_snapshot -> 'address' "
            + "from purchase p where p.id = s.purchase_id) end)::text as delivery_address, s.delivery_address_changed";

    private final NamedParameterJdbcTemplate jdbc;

    PurchaseStore(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static OffsetDateTime utc(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    // ------------------------------------------------------------------------------------------------ writes

    public void insertPurchase(PurchaseRow p) {
        jdbc.update("insert into purchase (id, organization_id, cart_id, calculation_id, variant_id, branch_id, branch_snapshot, "
                + "desired_delivery_date, variant_snapshot, created_by, created_at, plan, totals, options) values (:id, :org, :cart, :calc, "
                + ":variant, :branch, cast(:branchSnapshot as jsonb), :date, cast(:variantSnapshot as jsonb), :by, :at, :plan, "
                + "cast(:totals as jsonb), cast(:options as jsonb))",
                new MapSqlParameterSource().addValue("id", p.id()).addValue("org", p.organizationId()).addValue("cart", p.cartId())
                        .addValue("calc", p.calculationId()).addValue("variant", p.variantId()).addValue("branch", p.branchId())
                        .addValue("branchSnapshot", p.branchSnapshot()).addValue("date", p.desiredDeliveryDate())
                        .addValue("variantSnapshot", p.variantSnapshot()).addValue("by", p.createdBy())
                        .addValue("at", utc(p.createdAt())).addValue("plan", p.plan()).addValue("totals", p.totals()).addValue("options", p.options()));
    }

    /** D-40: the time of the earliest line of the cart, kept in the purchase made from it; null for a cart without lines. */
    public void stampCartStart(UUID purchaseId, UUID cartId) {
        jdbc.update("update purchase set cart_started_at = (select min(added_at) from cart_line where cart_id = :cart) where id = :id",
                new MapSqlParameterSource().addValue("id", purchaseId).addValue("cart", cartId));
    }

    /** F-HIS-05: keeps the purchase under a title (a new title renames it). */
    public void save(UUID organizationId, UUID purchaseId, String title, Instant at, UUID userId) {
        jdbc.update("update purchase set saved_title = :title, saved_at = :at, saved_by_user_id = :by "
                + "where id = :id and organization_id = :org",
                new MapSqlParameterSource().addValue("title", title).addValue("at", utc(at)).addValue("by", userId)
                        .addValue("id", purchaseId).addValue("org", organizationId));
    }

    public void unsave(UUID organizationId, UUID purchaseId) {
        jdbc.update("update purchase set saved_title = null, saved_at = null, saved_by_user_id = null "
                + "where id = :id and organization_id = :org",
                new MapSqlParameterSource().addValue("id", purchaseId).addValue("org", organizationId));
    }

    public void insertSubOrder(SubOrderRow s) {
        jdbc.update("insert into sub_order (id, purchase_id, supplier_id, supplier_snapshot, lines, goods_total_amount, "
                + "goods_total_currency, delivery, minimum_order, total_amount, total_currency, open_questions, status, "
                + "generated_request_text, request_text, request_text_edited, terms_changed, created_at, updated_at, version, "
                + "fulfillment, pickup_address, delivery_address, delivery_address_changed) "
                + "values (:id, :purchase, :supplier, cast(:supplierSnapshot as jsonb), cast(:lines as jsonb), :goods, :goodsCur, "
                + "cast(:delivery as jsonb), cast(:minimum as jsonb), :total, :totalCur, cast(:questions as jsonb), :status, "
                + ":generated, :text, :edited, :changed, :at, :at, :version, :fulfillment, :pickupAddress, "
                + "cast(:deliveryAddress as jsonb), :addressChanged)",
                new MapSqlParameterSource().addValue("id", s.id()).addValue("purchase", s.purchaseId())
                        .addValue("supplier", s.supplierId()).addValue("supplierSnapshot", s.supplierSnapshot())
                        .addValue("lines", s.lines()).addValue("goods", s.goodsTotalAmount())
                        .addValue("goodsCur", s.goodsTotalCurrency()).addValue("delivery", s.delivery())
                        .addValue("minimum", s.minimumOrder()).addValue("total", s.totalAmount())
                        .addValue("totalCur", s.totalCurrency()).addValue("questions", s.openQuestions())
                        .addValue("status", s.status()).addValue("generated", s.generatedRequestText())
                        .addValue("text", s.requestText()).addValue("edited", s.requestTextEdited())
                        .addValue("changed", s.termsChanged()).addValue("at", utc(s.createdAt())).addValue("version", s.version())
                        .addValue("fulfillment", s.fulfillment()).addValue("pickupAddress", s.pickupAddress())
                        .addValue("deliveryAddress", s.deliveryAddress()).addValue("addressChanged", s.deliveryAddressChanged()));
    }

    public void insertEvent(EventRow e) {
        jdbc.update("insert into sub_order_event (id, sub_order_id, type, at, by_user_id, comment, previous_terms, new_terms) "
                + "values (:id, :sub, :type, :at, :by, :comment, cast(:previous as jsonb), cast(:new as jsonb))",
                new MapSqlParameterSource().addValue("id", e.id()).addValue("sub", e.subOrderId()).addValue("type", e.type())
                        .addValue("at", utc(e.at())).addValue("by", e.byUserId()).addValue("comment", e.comment())
                        .addValue("previous", e.previousTerms()).addValue("new", e.newTerms()));
    }

    /** @return false when the version moved meanwhile: the caller answers a conflict */
    public boolean updateText(UUID subOrderId, long version, String text, boolean edited, Instant now) {
        return jdbc.update("update sub_order set request_text = :text, request_text_edited = :edited, updated_at = :now, "
                + "version = version + 1 where id = :id and version = :version",
                new MapSqlParameterSource().addValue("text", text).addValue("edited", edited).addValue("now", utc(now))
                        .addValue("id", subOrderId).addValue("version", version)) == 1;
    }

    /** @return false when the version moved meanwhile */
    public boolean updateStatus(UUID subOrderId, long version, String status, boolean termsChanged, Instant now) {
        return jdbc.update("update sub_order set status = :status, terms_changed = :changed, updated_at = :now, "
                + "version = version + 1 where id = :id and version = :version",
                new MapSqlParameterSource().addValue("status", status).addValue("changed", termsChanged)
                        .addValue("now", utc(now)).addValue("id", subOrderId).addValue("version", version)) == 1;
    }

    // ------------------------------------------------------------------------------------------------ reads

    public Optional<PurchaseRow> findPurchase(UUID organizationId, UUID purchaseId) {
        return jdbc.query("select " + PURCHASE_COLUMNS + " from purchase p where p.id = :id and p.organization_id = :org",
                new MapSqlParameterSource().addValue("id", purchaseId).addValue("org", organizationId),
                PurchaseStore::purchase).stream().findFirst();
    }

    /** A sub-order of this purchase; the purchase has been found with the organization already. */
    public Optional<SubOrderRow> findSubOrder(UUID purchaseId, UUID subOrderId) {
        return jdbc.query("select " + SUB_COLUMNS + " from sub_order s where s.id = :id and s.purchase_id = :purchase",
                new MapSqlParameterSource().addValue("id", subOrderId).addValue("purchase", purchaseId),
                PurchaseStore::subOrder).stream().findFirst();
    }

    public List<SubOrderRow> subOrdersOf(Collection<UUID> purchaseIds) {
        if (purchaseIds.isEmpty()) {
            return List.of();
        }
        return jdbc.query("select " + SUB_COLUMNS + " from sub_order s where s.purchase_id in (:ids) "
                + "order by s.supplier_snapshot -> 'supplier' ->> 'name', s.id",
                new MapSqlParameterSource().addValue("ids", purchaseIds), PurchaseStore::subOrder);
    }

    public List<EventRow> eventsOf(Collection<UUID> subOrderIds) {
        if (subOrderIds.isEmpty()) {
            return List.of();
        }
        return jdbc.query("select id, sub_order_id, type, at, by_user_id, comment, previous_terms::text as previous_terms, "
                + "new_terms::text as new_terms from sub_order_event where sub_order_id in (:ids) order by at, id",
                new MapSqlParameterSource().addValue("ids", subOrderIds), (rs, n) -> new EventRow(rs.getObject("id", UUID.class),
                        rs.getObject("sub_order_id", UUID.class), rs.getString("type"),
                        rs.getObject("at", OffsetDateTime.class).toInstant(), rs.getObject("by_user_id", UUID.class),
                        rs.getString("comment"), rs.getString("previous_terms"), rs.getString("new_terms")));
    }

    /**
     * The history of the organization, newest first by default; {@code newestFirst} false reverses it. {@code bySavedAt}
     * orders by the time of saving (the saved baskets).
     */
    public Page<PurchaseRow> list(Filter filter, Pageable pageable, boolean newestFirst, boolean bySavedAt) {
        MapSqlParameterSource params = new MapSqlParameterSource().addValue("org", filter.organizationId());
        List<String> where = new ArrayList<>(List.of("p.organization_id = :org"));
        if (filter.branchId() != null) {
            where.add("p.branch_id = :branch");
            params.addValue("branch", filter.branchId());
        }
        if (filter.supplierId() != null) {
            where.add("exists (select 1 from sub_order s where s.purchase_id = p.id and s.supplier_id = :supplier)");
            params.addValue("supplier", filter.supplierId());
        }
        if (filter.statuses() != null && !filter.statuses().isEmpty()) {
            where.add("exists (select 1 from sub_order s where s.purchase_id = p.id and s.status in (:statuses))");
            params.addValue("statuses", filter.statuses());
        }
        if (filter.from() != null) {
            where.add("(p.created_at at time zone 'Asia/Almaty')::date >= :from");
            params.addValue("from", filter.from());
        }
        if (filter.to() != null) {
            where.add("(p.created_at at time zone 'Asia/Almaty')::date <= :to");
            params.addValue("to", filter.to());
        }
        if (filter.savedOnly()) {
            where.add("p.saved_at is not null");
        }
        if (filter.titleText() != null) {
            where.add("lower(p.saved_title) like :title escape '!'");
            params.addValue("title", "%" + filter.titleText().replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%");
        }
        String clause = String.join(" and ", where);
        Long total = jdbc.queryForObject("select count(*) from purchase p where " + clause, params, Long.class);
        String direction = newestFirst ? "desc" : "asc";
        params.addValue("limit", pageable.getPageSize()).addValue("offset", pageable.getOffset());
        List<PurchaseRow> rows = jdbc.query("select " + PURCHASE_COLUMNS + " from purchase p where " + clause
                + " order by " + (bySavedAt ? "p.saved_at " : "p.created_at ") + direction + ", p.id " + direction
                + " limit :limit offset :offset", params,
                PurchaseStore::purchase);
        return new PageImpl<>(rows, pageable, total == null ? 0 : total);
    }

    private static PurchaseRow purchase(ResultSet rs, int n) throws SQLException {
        java.sql.Date date = rs.getDate("desired_delivery_date");
        OffsetDateTime savedAt = rs.getObject("saved_at", OffsetDateTime.class);
        return new PurchaseRow(rs.getObject("id", UUID.class), rs.getObject("organization_id", UUID.class),
                rs.getObject("cart_id", UUID.class), rs.getObject("calculation_id", UUID.class),
                rs.getObject("variant_id", UUID.class), rs.getObject("branch_id", UUID.class), rs.getString("branch_snapshot"),
                date == null ? null : date.toLocalDate(), rs.getString("variant_snapshot"), rs.getObject("created_by", UUID.class),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(), rs.getString("plan"), rs.getString("totals"),
                rs.getString("saved_title"), savedAt == null ? null : savedAt.toInstant(), rs.getObject("saved_by_user_id", UUID.class), rs.getString("options"));
    }

    private static SubOrderRow subOrder(ResultSet rs, int n) throws SQLException {
        return new SubOrderRow(rs.getObject("id", UUID.class), rs.getObject("purchase_id", UUID.class),
                rs.getObject("supplier_id", UUID.class), rs.getString("supplier_snapshot"), rs.getString("lines"),
                rs.getBigDecimal("goods_total_amount"), rs.getString("goods_total_currency"), rs.getString("delivery"),
                rs.getString("minimum_order"), rs.getBigDecimal("total_amount"), rs.getString("total_currency"),
                rs.getString("open_questions"), rs.getString("status"), rs.getString("generated_request_text"),
                rs.getString("request_text"), rs.getBoolean("request_text_edited"), rs.getBoolean("terms_changed"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                rs.getObject("updated_at", OffsetDateTime.class).toInstant(), rs.getLong("version"), rs.getString("fulfillment"),
                rs.getString("pickup_address"), rs.getString("delivery_address"), rs.getBoolean("delivery_address_changed"));
    }
}
