package kz.optibuy.procurement;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.procurement.persistence.PurchaseStatisticsStore;
import kz.optibuy.procurement.persistence.PurchaseStatisticsStore.Totals;
import kz.optibuy.procurement.persistence.PurchaseStatisticsStore.YearTotals;
import kz.optibuy.shared.money.Money;

/**
 * Numbers about purchases and their sub-orders for {@code analytics} (D-40): what a supplier got in a period and what a cafe
 * bought in a year. It does not check the access of a user: the caller has called {@code OrganizationAccess#require} and made
 * sure that the organization is a supplier or a cafe. The days and the year are days of Almaty.
 * <p>
 * The sums count only lines with a known total (an unknown price is never a zero) and the delivery whose cost is known.
 * Cafes are counted, never named: the supplier side returns numbers of cafes and nothing that identifies one.
 */
@Service
public class PurchaseStatistics {

    private static final ZoneId ALMATY = ZoneId.of("Asia/Almaty");
    private static final int TOP_OFFERS = 10;
    private static final int TOP_PAIRS = 10;
    private static final int TOP_PRODUCTS = 10;
    private static final int TOP_SUPPLIERS = 5;

    /** Sub-orders of a day of the period. */
    public record DayOrders(LocalDate date, long orders) {
    }

    public record OfferOrders(UUID offerId, String name, String brand, long orders, BigDecimal quantity, String saleUnitName,
            Money revenueKnown) {
    }

    public record OfferPair(UUID a, String aName, UUID b, String bName, long together) {
    }

    /**
     * @param orderedCafes cafes that made a sub-order to the supplier in the period
     * @param newCafes of them, cafes whose first sub-order to the supplier is in the period
     * @param revenueKnown the sum of the lines with a known total
     * @param ordersWithKnownRevenue sub-orders with at least one such line
     * @param daily only the days with orders, by date
     */
    public record SupplierOrders(long orders, long confirmedOrders, long orderedCafes, long newCafes, Money revenueKnown,
            long ordersWithKnownRevenue, List<DayOrders> daily, List<OfferOrders> topOffers, List<OfferPair> pairs) {

        public long returningCafes() {
            return orderedCafes - newCafes;
        }
    }

    public record ProductTimes(UUID productId, String name, String brand, long times) {
    }

    public record SupplierShare(UUID supplierId, String name, long subOrders, Money spentKnown) {
    }

    public record MonthTotals(int month, long purchases, Money spentKnown) {
    }

    /**
     * @param medianPurchaseMinutes null when no purchase of the year knows when its cart was started (made before D-40)
     * @param pickupShare share of the sub-orders made for pickup, 0..1; null without sub-orders
     * @param byMonth always twelve elements
     */
    public record CafeYear(long purchases, long subOrders, long suppliersUsed, Money spentKnown, BigDecimal medianPurchaseMinutes,
            List<ProductTimes> topProducts, List<SupplierShare> topSuppliers, List<MonthTotals> byMonth, BigDecimal pickupShare) {
    }

    private final PurchaseStatisticsStore store;

    PurchaseStatistics(PurchaseStatisticsStore store) {
        this.store = store;
    }

    /**
     * What the supplier got from cafes between the two days, both included.
     *
     * @param minimumPair a pair of offers is returned when it was ordered together in at least this many sub-orders
     */
    @Transactional(readOnly = true)
    public SupplierOrders forSupplier(UUID supplierId, LocalDate from, LocalDate to, int minimumPair) {
        Instant start = from.atStartOfDay(ALMATY).toInstant();
        Instant end = to.plusDays(1).atStartOfDay(ALMATY).toInstant();
        Totals totals = store.supplierTotals(supplierId, start, end);
        List<DayOrders> daily = store.supplierOrdersByDay(supplierId, start, end).stream()
                .map(row -> new DayOrders(row.day(), row.orders())).toList();
        List<OfferOrders> top = store.supplierTopOffers(supplierId, start, end, TOP_OFFERS).stream()
                .map(row -> new OfferOrders(row.offerId(), row.name(), row.brand(), row.orders(), row.quantity(),
                        row.unit() == null ? "" : row.unit(), money(row.revenue()))).toList();
        List<OfferPair> pairs = store.supplierPairs(supplierId, start, end, minimumPair, TOP_PAIRS).stream()
                .map(row -> new OfferPair(row.a(), row.aName(), row.b(), row.bName(), row.together())).toList();
        return new SupplierOrders(totals.orders(), totals.confirmed(), totals.cafes(), totals.newCafes(), money(totals.revenue()),
                totals.ordersWithRevenue(), daily, top, pairs);
    }

    /** What the cafe bought in the year (days of Almaty). */
    @Transactional(readOnly = true)
    public CafeYear forCafe(UUID organizationId, int year) {
        Instant start = LocalDate.of(year, 1, 1).atStartOfDay(ALMATY).toInstant();
        Instant end = LocalDate.of(year + 1, 1, 1).atStartOfDay(ALMATY).toInstant();
        YearTotals totals = store.yearTotals(organizationId, start, end);
        List<ProductTimes> products = store.topProducts(organizationId, start, end, TOP_PRODUCTS).stream()
                .map(row -> new ProductTimes(row.productId(), row.name(), row.brand(), row.times())).toList();
        List<SupplierShare> suppliers = store.topSuppliers(organizationId, start, end, TOP_SUPPLIERS).stream()
                .map(row -> new SupplierShare(row.supplierId(), row.name(), row.subOrders(), money(row.spent()))).toList();
        List<MonthTotals> months = new java.util.ArrayList<>();
        var rows = store.byMonth(organizationId, start, end);
        for (int month = 1; month <= 12; month++) {
            final int current = month;
            months.add(rows.stream().filter(row -> row.month() == current).findFirst()
                    .map(row -> new MonthTotals(current, row.purchases(), money(row.spent())))
                    .orElse(new MonthTotals(current, 0, Money.zero(Money.KZT))));
        }
        BigDecimal pickupShare = totals.subOrders() == 0 ? null
                : BigDecimal.valueOf(totals.pickups()).divide(BigDecimal.valueOf(totals.subOrders()), 3, RoundingMode.HALF_UP);
        BigDecimal median = totals.medianMinutes() == null ? null : totals.medianMinutes().setScale(1, RoundingMode.HALF_UP);
        return new CafeYear(totals.purchases(), totals.subOrders(), totals.suppliers(), money(totals.spent()), median, products,
                suppliers, List.copyOf(months), pickupShare);
    }

    private static Money money(BigDecimal amount) {
        return Money.ofRounded(amount == null ? BigDecimal.ZERO : amount, Money.KZT);
    }
}
