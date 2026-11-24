package kz.optibuy.analytics.service;

import static kz.optibuy.identity.Permission.SUPPLIER_DATA_READ;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.annotation.JsonProperty;

import kz.optibuy.analytics.persistence.AnalyticsStore;
import kz.optibuy.analytics.persistence.AnalyticsStore.DayKindCount;
import kz.optibuy.procurement.PurchaseStatistics;
import kz.optibuy.procurement.PurchaseStatistics.SupplierOrders;
import kz.optibuy.shared.api.FieldValidationException;
import kz.optibuy.shared.money.Money;
import kz.optibuy.supplier.OwnSupplier;
import kz.optibuy.supplier.SupplierDirectory;

/**
 * What a supplier sees about its own page and its sub-orders (D-40, {@code GET …/supplier/analytics}).
 * <p>
 * <b>The cafes are never named.</b> The answer has numbers only; the number of cafes is {@code null} below {@link #K} (what a
 * count of one or two says about a single cafe is not for the supplier), and a pair of offers is shown only when it was ordered
 * together at least {@link #K} times. The supplier is the one of the organization of the path: a user reads only the numbers of
 * its own supplier, whatever else is in the request.
 * <p>
 * <b>Live, not cached.</b> Everything is counted at the moment of the request, by indexed queries (the daily facts by supplier and
 * day, the sub-orders by supplier and time), so {@code updatedAt} is "now": that is fresher than the contract's "not more often
 * than every 15 minutes" and needs no table of aggregates to keep in step.
 */
@Service
public class SupplierAnalytics {

    /** The threshold of the k-anonymity of the contract. */
    public static final int K = 3;
    static final int DEFAULT_DAYS = 30;
    static final int MAX_DAYS = 366;
    private static final ZoneId ALMATY = ZoneId.of("Asia/Almaty");

    public record Period(LocalDate from, LocalDate to) {
    }

    public record Funnel(long profileViews, long offerViews, long cartAdds, long orders, long confirmedOrders) {
    }

    /** A number of cafes; {@code null} below the threshold. {@code new} cannot be the name of a component. */
    public record Cafes(Long viewed, Long ordered, @JsonProperty("new") Long newCafes, Long returning) {
    }

    public record Day(LocalDate date, long profileViews, long offerViews, long cartAdds, long orders) {
    }

    public record TopOffer(UUID offerId, String name, String brand, long orders, String quantity, String saleUnitName,
            Money revenueKnown) {
    }

    public record PairOffer(UUID offerId, String name) {
    }

    public record Pair(PairOffer a, PairOffer b, long together) {
    }

    /** {@code SupplierAnalytics} of the contract. */
    public record View(Period period, Funnel funnel, Cafes cafes, Money revenueKnown, Money averageOrderKnown, List<Day> daily,
            List<TopOffer> topOffers, List<Pair> pairs, Instant updatedAt) {
    }

    private final SupplierDirectory suppliers;
    private final AnalyticsStore store;
    private final PurchaseStatistics orders;
    private final Clock clock;

    SupplierAnalytics(SupplierDirectory suppliers, AnalyticsStore store, PurchaseStatistics orders, ObjectProvider<Clock> clock) {
        this.suppliers = suppliers;
        this.store = store;
        this.orders = orders;
        this.clock = clock.getIfAvailable(Clock::systemUTC);
    }

    /**
     * @param from the first day, or {@code null}: 29 days before {@code to}
     * @param to the last day (included), or {@code null}: today in Almaty
     * @throws kz.optibuy.shared.api.ApiException 404 for an organization that is not the user's and for a cafe, 403 without the right
     * @throws FieldValidationException 400 when {@code from} is after {@code to} or the period is longer than 366 days
     */
    @Transactional // not read-only: the first visit of a supplier makes its profile (SupplierDirectory#authorizeOwn)
    public View get(UUID organizationId, UUID userId, LocalDate from, LocalDate to) {
        // the door of the supplier cabinet; "own" is the only supplier this answer is about
        OwnSupplier own = suppliers.authorizeOwn(organizationId, userId, SUPPLIER_DATA_READ);
        Period period = period(from, to);
        UUID supplierId = own.id();

        List<DayKindCount> facts = store.dailyCounts(supplierId, period.from(), period.to());
        SupplierOrders made = orders.forSupplier(supplierId, period.from(), period.to(), K);

        Map<LocalDate, long[]> byDay = new HashMap<>();
        long profileViews = 0;
        long offerViews = 0;
        long cartAdds = 0;
        for (DayKindCount fact : facts) {
            long[] day = byDay.computeIfAbsent(fact.day(), d -> new long[4]);
            switch (fact.kind()) {
                case AnalyticsStore.KIND_PROFILE_VIEW -> {
                    day[0] += fact.count();
                    profileViews += fact.count();
                }
                case AnalyticsStore.KIND_OFFER_VIEW -> {
                    day[1] += fact.count();
                    offerViews += fact.count();
                }
                case AnalyticsStore.KIND_CART_ADD -> {
                    day[2] += fact.count();
                    cartAdds += fact.count();
                }
                default -> {
                }
            }
        }
        made.daily().forEach(day -> byDay.computeIfAbsent(day.date(), d -> new long[4])[3] += day.orders());

        // every date of the period is there, a quiet one with zeros
        List<Day> daily = new ArrayList<>();
        for (LocalDate date = period.from(); !date.isAfter(period.to()); date = date.plusDays(1)) {
            long[] counts = byDay.getOrDefault(date, new long[4]);
            daily.add(new Day(date, counts[0], counts[1], counts[2], counts[3]));
        }

        Money average = made.ordersWithKnownRevenue() == 0 ? null
                : Money.ofRounded(made.revenueKnown().amount().divide(BigDecimal.valueOf(made.ordersWithKnownRevenue()), 6,
                        RoundingMode.HALF_UP), Money.KZT);
        Cafes cafes = new Cafes(atLeastK(store.viewingCafes(supplierId, period.from(), period.to())), atLeastK(made.orderedCafes()),
                atLeastK(made.newCafes()), atLeastK(made.returningCafes()));
        List<TopOffer> top = made.topOffers().stream().map(offer -> new TopOffer(offer.offerId(), offer.name(), offer.brand(),
                offer.orders(), decimal(offer.quantity()), offer.saleUnitName(), offer.revenueKnown())).toList();
        List<Pair> pairs = made.pairs().stream()
                .filter(pair -> pair.together() >= K)
                .map(pair -> new Pair(new PairOffer(pair.a(), pair.aName()), new PairOffer(pair.b(), pair.bName()), pair.together()))
                .toList();
        return new View(period, new Funnel(profileViews, offerViews, cartAdds, made.orders(), made.confirmedOrders()), cafes,
                made.revenueKnown(), average, daily, top, pairs, clock.instant().truncatedTo(ChronoUnit.SECONDS));
    }

    private Period period(LocalDate from, LocalDate to) {
        LocalDate last = to != null ? to : LocalDate.now(clock.withZone(ALMATY));
        LocalDate first = from != null ? from : last.minusDays(DEFAULT_DAYS - 1);
        if (first.isAfter(last)) {
            throw new FieldValidationException("from", "VALIDATION.periodOrder");
        }
        if (ChronoUnit.DAYS.between(first, last) + 1 > MAX_DAYS) {
            throw new FieldValidationException("to", "VALIDATION.periodTooLong");
        }
        return new Period(first, last);
    }

    /** The contract's Decimal: a string without trailing zeros, never in exponent form. */
    private static String decimal(BigDecimal value) {
        BigDecimal stripped = value.stripTrailingZeros();
        return (stripped.scale() < 0 ? stripped.setScale(0) : stripped).toPlainString();
    }

    private static Long atLeastK(long cafes) {
        return cafes < K ? null : cafes;
    }
}
