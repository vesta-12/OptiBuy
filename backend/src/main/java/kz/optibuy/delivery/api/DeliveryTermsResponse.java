package kz.optibuy.delivery.api;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import kz.optibuy.delivery.MinimumOrderInfo;
import kz.optibuy.delivery.ZoneTermsInfo;
import kz.optibuy.delivery.service.DeliveryTermsService.TermsView;
import kz.optibuy.delivery.service.DeliveryTermsService.ZoneView;
import kz.optibuy.shared.measure.LocalizedText;

/**
 * {@code DeliveryTerms} of {@code docs/api/06-supplier.md}. The cost rule and the minimum order are unions on the
 * contract, so they are maps with exactly the fields of their kind.
 */
public record DeliveryTermsResponse(List<ZoneTermsResponse> zones, Map<String, Object> minimumOrder, PickupResponse pickup,
        LocalizedText notes, Instant updatedAt, long version) {

    /** {@code PickupTerms} (D-38). */
    public record PickupResponse(boolean available, LocalizedText note) {
    }

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    public record ZoneTermsResponse(UUID zoneId, String zoneName, Map<String, Object> cost, Integer leadTimeDays,
            List<String> deliveryDays, String cutoffTime) {
    }

    static DeliveryTermsResponse of(TermsView view, Locale language) {
        return new DeliveryTermsResponse(view.zones().stream().map(zone -> zone(zone, language)).toList(),
                minimumOrder(view.minimumOrder()), new PickupResponse(view.pickup().available(), view.pickup().note()), view.notes(), view.updatedAt(), view.version());
    }

    private static ZoneTermsResponse zone(ZoneView view, Locale language) {
        ZoneTermsInfo terms = view.terms();
        String name = view.zone() == null ? terms.zoneId().toString() : view.zone().name(language);
        return new ZoneTermsResponse(terms.zoneId(), name, costRule(terms), terms.leadTimeDays(), terms.deliveryDays(),
                terms.cutoffTime() == null ? null : terms.cutoffTime().format(TIME));
    }

    private static Map<String, Object> costRule(ZoneTermsInfo terms) {
        Map<String, Object> rule = new LinkedHashMap<>();
        rule.put("kind", terms.costKind());
        switch (terms.costKind()) {
            case "FIXED" -> rule.put("cost", terms.cost());
            case "FREE_FROM" -> {
                rule.put("threshold", terms.threshold());
                rule.put("otherwise", terms.otherwise());
            }
            default -> {
            }
        }
        return rule;
    }

    private static Map<String, Object> minimumOrder(MinimumOrderInfo minimum) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("kind", minimum.kind());
        if (minimum.kind().equals("AMOUNT")) {
            result.put("amount", minimum.amount());
            result.put("includesDelivery", minimum.includesDelivery());
        }
        return result;
    }
}
