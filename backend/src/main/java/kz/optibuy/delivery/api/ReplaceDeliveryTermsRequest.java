package kz.optibuy.delivery.api;

import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import kz.optibuy.delivery.service.DeliveryTermsService.MinimumOrderInput;
import kz.optibuy.delivery.service.DeliveryTermsService.PickupInput;
import kz.optibuy.delivery.service.DeliveryTermsService.Replacement;
import kz.optibuy.delivery.service.DeliveryTermsService.ZoneInput;
import kz.optibuy.shared.measure.LocalizedText;
import kz.optibuy.shared.measure.Tri;
import kz.optibuy.shared.money.Money;

/**
 * {@code PUT …/supplier/delivery-terms} ({@code docs/api/06-supplier.md}): all the zones, the minimum order, the notes
 * the optional pickup terms (D-38; absent = unchanged) and the {@code version} the client saw. It replaces what was there. A zone without a {@code cost} has the rule
 * {@code UNKNOWN}; {@code FREE} is only what is sent.
 */
public record ReplaceDeliveryTermsRequest(
        @NotNull List<ZoneTermsRequest> zones,
        @NotNull MinimumOrderRequest minimumOrder,
        LocalizedText notes,
        PickupRequest pickup,
        @NotNull @PositiveOrZero Long version) {

    /** D-38: {@code PickupTerms}; the whole object is optional, absent means "unchanged". */
    public record PickupRequest(@NotNull Boolean available, LocalizedText note) {
    }

    /** {@code zoneName} of the contract is not sent: the server knows the zone. */
    public record ZoneTermsRequest(UUID zoneId, CostRuleRequest cost, Integer leadTimeDays, List<String> deliveryDays,
            String cutoffTime) {
    }

    /** {@code DeliveryCostRule}: {@code cost} for {@code FIXED}; {@code threshold} and {@code otherwise} for {@code FREE_FROM}. */
    public record CostRuleRequest(String kind, Money cost, Money threshold, Money otherwise) {
    }

    public record MinimumOrderRequest(String kind, Money amount, Tri includesDelivery) {
    }

    Replacement toService() {
        List<ZoneInput> inputs = zones.stream().map(zone -> zone == null ? null : new ZoneInput(zone.zoneId(),
                zone.cost() == null ? null : zone.cost().kind(),
                zone.cost() == null ? null : zone.cost().cost(),
                zone.cost() == null ? null : zone.cost().threshold(),
                zone.cost() == null ? null : zone.cost().otherwise(),
                zone.leadTimeDays(), zone.deliveryDays(), zone.cutoffTime())).toList();
        return new Replacement(inputs, new MinimumOrderInput(minimumOrder.kind(), minimumOrder.amount(),
                minimumOrder.includesDelivery()), notes,
                pickup == null ? null : new PickupInput(pickup.available(), pickup.note()));
    }
}
