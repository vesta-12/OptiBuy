package kz.optibuy.delivery;

import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import kz.optibuy.shared.money.Money;

/**
 * The delivery terms of a supplier for one zone ({@code ZoneTerms} of {@code docs/api/03-catalog.md}).
 * {@code costKind} is {@code FIXED|FREE|FREE_FROM|BY_AGREEMENT|UNKNOWN}: {@code cost} is set only for {@code FIXED},
 * {@code threshold} only for {@code FREE_FROM}, and {@code otherwise} (the cost below the threshold) only for
 * {@code FREE_FROM} when it is known. {@code UNKNOWN} is never free. {@code leadTimeDays}, {@code deliveryDays}
 * (MON..SUN) and {@code cutoffTime} are {@code null} when the supplier has not said.
 */
public record ZoneTermsInfo(UUID zoneId, String costKind, Money cost, Money threshold, Money otherwise,
        Integer leadTimeDays, List<String> deliveryDays, LocalTime cutoffTime) {

    public ZoneTermsInfo {
        deliveryDays = deliveryDays == null ? null : List.copyOf(deliveryDays);
    }
}
