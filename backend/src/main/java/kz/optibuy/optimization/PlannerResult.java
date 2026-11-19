package kz.optibuy.optimization;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;

import kz.optibuy.shared.measure.Tri;
import kz.optibuy.shared.money.Money;

/** The plans for a cart: {@code asIs} always, {@code fewerDeliveries} only when it has fewer deliveries (D-33). */
public record PlannerResult(Plan asIs, Plan fewerDeliveries) {

    public enum Kind { AS_IS, FEWER_DELIVERIES }

    public enum DeliveryKind { KNOWN, FREE, UNKNOWN }

    public enum UnknownDeliveryReason { NOT_SPECIFIED, BY_AGREEMENT, ZONE_UNKNOWN }

    /** {@code KNOWN} with {@code cost}, {@code FREE}, or {@code UNKNOWN} with {@code reason}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DeliveryCost(DeliveryKind kind, Money cost, UnknownDeliveryReason reason) {
    }

    /** {@code shortfall} only when the minimum is certainly not met. */
    public record MinimumOrderCheck(Tri met, Money shortfall) {
    }

    /** {@code fromOfferId}: the line of the cart this one replaced (only in {@code FEWER_DELIVERIES}). */
    public record PlanLine(UUID lineId, UUID offerId, UUID fromOfferId, BigDecimal quantity, Money unitPrice, Money lineTotal) {
    }

    public record Part(UUID supplierId, List<PlanLine> lines, Money goodsTotal, DeliveryCost delivery,
            MinimumOrderCheck minimumOrder, Money total) {
    }

    public record Totals(Money goodsKnown, Money deliveryKnown, Money total) {
    }

    /** {@code differenceFromAsIs}: this total minus the total of {@code AS_IS}; null when either is unknown. */
    public record Plan(Kind kind, List<Part> parts, int deliveriesCount, Totals totals, Money differenceFromAsIs,
            int replacements) {
    }
}
