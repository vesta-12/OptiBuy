package kz.optibuy.analytics.service;

import static kz.optibuy.identity.Permission.PURCHASES_READ;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.JsonNode;

import kz.optibuy.analytics.persistence.AnalyticsStore;
import kz.optibuy.identity.CafeBranches;
import kz.optibuy.identity.OrganizationAccess;
import kz.optibuy.procurement.PurchaseStatistics;
import kz.optibuy.procurement.PurchaseStatistics.CafeYear;
import kz.optibuy.shared.api.FieldValidationException;
import kz.optibuy.shared.money.Money;

/**
 * The year of a cafe (D-40, {@code GET …/insights}) and the active time its people spend on the purchase screens
 * ({@code POST …/insights/activity}). Both are data of the organization, for its members only: every method starts with the
 * access check and the check that the organization is a cafe, and the numbers are those of the organization of the path.
 */
@Service
public class CafeInsights {

    /** At most 16 hours a day for one user, all screens and all organizations together; the rest of a request is dropped. */
    public static final int DAY_CAP_SECONDS = 16 * 3600;
    static final int MAX_SECONDS = 3600;
    static final int FIRST_YEAR = 2000;
    static final int LAST_YEAR = 2100;
    private static final ZoneId ALMATY = ZoneId.of("Asia/Almaty");
    private static final BigDecimal SIXTY = BigDecimal.valueOf(60);

    public record AreaMinutes(ActivityArea area, BigDecimal minutes) {
    }

    /** {@code CafeYearInsights} of the contract. */
    public record View(int year, long purchases, long subOrders, long suppliersUsed, Money spentKnown, BigDecimal medianPurchaseMinutes,
            BigDecimal activeMinutes, List<AreaMinutes> activeMinutesByArea, BigDecimal averageActiveMinutesPerPurchase,
            List<CafeYearProduct> topProducts, List<CafeYearSupplier> topSuppliers, List<CafeYearMonth> byMonth, BigDecimal pickupShare) {
    }

    public record CafeYearProduct(UUID productId, String name, String brand, long times) {
    }

    public record CafeYearSupplier(UUID supplierId, String name, long subOrders, Money spentKnown) {
    }

    public record CafeYearMonth(int month, long purchases, Money spentKnown) {
    }

    private final OrganizationAccess access;
    private final CafeBranches cafes;
    private final PurchaseStatistics statistics;
    private final AnalyticsStore store;
    private final Clock clock;
    private final java.time.MonthDay yearOpens;

    CafeInsights(OrganizationAccess access, CafeBranches cafes, PurchaseStatistics statistics, AnalyticsStore store,
            AnalyticsProperties properties, ObjectProvider<Clock> clock) {
        this.access = access;
        this.cafes = cafes;
        this.statistics = statistics;
        this.store = store;
        this.clock = clock.getIfAvailable(Clock::systemUTC);
        this.yearOpens = properties.yearOpensOn();
    }

    /**
     * The newest year that can be read on that day: the current one from {@code yearOpens} (1 December), else the one before.
     */
    static int newestOpenYear(LocalDate today, java.time.MonthDay yearOpens) {
        return today.isBefore(yearOpens.atYear(today.getYear())) ? today.getYear() - 1 : today.getYear();
    }

    /**
     * @param year {@code null}: the newest year that is open (see {@link #newestOpenYear})
     * @throws kz.optibuy.shared.api.ApiException 404 for an organization that is not the user's or not a cafe, 403 without the right
     * @throws FieldValidationException 400 for a year outside 2000..2100
     * @throws kz.optibuy.shared.api.ApiException 409 {@code INSIGHTS_NOT_READY} (with {@code availableFrom}) for a year that is not
     *         finished yet: the current one before {@code yearOpens}, or a later one
     */
    @Transactional(readOnly = true)
    public View get(UUID organizationId, UUID userId, Integer year) {
        access.require(organizationId, userId, PURCHASES_READ);
        cafes.requireCafe(organizationId);
        LocalDate today = today();
        int chosen = year != null ? year : newestOpenYear(today, yearOpens);
        if (chosen < FIRST_YEAR || chosen > LAST_YEAR) {
            throw new FieldValidationException("year", "VALIDATION.invalid");
        }
        // D-40: the year is shown when it is (nearly) over, not as a running counter
        LocalDate opensOn = yearOpens.atYear(chosen);
        if (today.isBefore(opensOn)) {
            throw AnalyticsErrors.insightsNotReady(opensOn);
        }
        CafeYear bought = statistics.forCafe(organizationId, chosen);
        Map<String, Long> seconds = store.activitySeconds(organizationId, LocalDate.of(chosen, 1, 1), LocalDate.of(chosen, 12, 31));

        List<AreaMinutes> byArea = new ArrayList<>();
        long total = 0;
        for (ActivityArea area : ActivityArea.values()) {
            long inArea = seconds.getOrDefault(area.name(), 0L);
            total += inArea;
            byArea.add(new AreaMinutes(area, minutes(inArea)));
        }
        BigDecimal active = minutes(total);
        BigDecimal perPurchase = bought.purchases() == 0 ? null
                : BigDecimal.valueOf(total).divide(SIXTY.multiply(BigDecimal.valueOf(bought.purchases())), 1, RoundingMode.HALF_UP);
        return new View(chosen, bought.purchases(), bought.subOrders(), bought.suppliersUsed(), bought.spentKnown(),
                bought.medianPurchaseMinutes(), active, byArea, perPurchase,
                bought.topProducts().stream().map(p -> new CafeYearProduct(p.productId(), p.name(), p.brand(), p.times())).toList(),
                bought.topSuppliers().stream()
                        .map(s -> new CafeYearSupplier(s.supplierId(), s.name(), s.subOrders(), s.spentKnown())).toList(),
                bought.byMonth().stream().map(m -> new CafeYearMonth(m.month(), m.purchases(), m.spentKnown())).toList(),
                bought.pickupShare());
    }

    /**
     * Adds the seconds of the body {@code {seconds: {AREA: n}}} to today of the user in this organization.
     *
     * @throws FieldValidationException 400 for a body without {@code seconds}, an unknown area, or a value that is not a whole
     *         number from 0 to 3600
     */
    @Transactional
    public void recordActivity(UUID organizationId, UUID userId, JsonNode body) {
        access.require(organizationId, userId, PURCHASES_READ);
        cafes.requireCafe(organizationId);
        Map<String, Integer> checked = checkedSeconds(body);
        if (checked.isEmpty()) {
            return;
        }
        store.addActivity(organizationId, userId, today(), checked, DAY_CAP_SECONDS);
    }

    private static Map<String, Integer> checkedSeconds(JsonNode body) {
        if (body == null || !body.isObject() || body.size() != 1 || !body.path("seconds").isObject()) {
            throw new FieldValidationException("seconds", "VALIDATION.required");
        }
        Map<String, Integer> checked = new LinkedHashMap<>();
        for (Map.Entry<String, JsonNode> entry : body.path("seconds").properties()) {
            ActivityArea area;
            try {
                area = ActivityArea.valueOf(entry.getKey());
            } catch (IllegalArgumentException unknown) {
                throw new FieldValidationException("seconds", "VALIDATION.invalid");
            }
            JsonNode value = entry.getValue();
            if (!value.isIntegralNumber() || !value.canConvertToInt() || value.intValue() < 0 || value.intValue() > MAX_SECONDS) {
                throw new FieldValidationException("seconds." + area.name(), "VALIDATION.secondsRange");
            }
            checked.put(area.name(), value.intValue());
        }
        return checked;
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(ALMATY));
    }

    private static BigDecimal minutes(long seconds) {
        return BigDecimal.valueOf(seconds).divide(SIXTY, 1, RoundingMode.HALF_UP);
    }
}
