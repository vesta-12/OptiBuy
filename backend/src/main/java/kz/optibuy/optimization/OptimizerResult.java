package kz.optibuy.optimization;

import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;

import kz.optibuy.shared.measure.Quantity;
import kz.optibuy.shared.measure.Tri;
import kz.optibuy.shared.money.Money;

/**
 * The plans of the optimizer (D-35), in the order of the contract: {@code AS_IS}, {@code CHEAPEST}, {@code FEWER_DELIVERIES},
 * {@code MY_SUPPLIERS}. {@code AS_IS} is always there; another plan may be infeasible, and is missing when it would cost more than
 * {@code AS_IS} (D-44). {@code recommended}: the feasible plan with the
 * lowest confirmed total, or null. {@code notProvenOptimal}: plans whose search hit the time limit with the best plan found;
 * the caller writes it to the log.
 */
public record OptimizerResult(List<Plan> plans, Kind recommended, List<Kind> notProvenOptimal) {

    public enum Kind { AS_IS, CHEAPEST, FEWER_DELIVERIES, MY_SUPPLIERS }

    /** Why an offer or a supplier is not admitted; the order is the order of priority when one reason must be named. */
    public enum Reason {
        BLOCKED, NOT_MY_SUPPLIER, NO_DELIVERY_TO_ZONE, TOO_LATE_FOR_DATE, ABSENT, PRICE_UNKNOWN, MINIMUM_NOT_MET,
        OVERBUY_NOT_ALLOWED, LOCKED_LINE, ALTERNATIVES_NOT_ALLOWED
    }

    /** What a line differs in from the cart: another supplier, another pack, an alternative product. */
    public enum Change { SUPPLIER, PACK, ALTERNATIVE }

    public enum Why { CHEAPEST_FOR_LINES, ONLY_OPTION, SAVES_DELIVERY, AS_IN_CART, MY_SUPPLIER }

    public enum ClarificationKind { DELIVERY_UNKNOWN, MINIMUM_UNKNOWN, ZONE_UNKNOWN, AVAILABILITY_UNKNOWN, PRICE_ON_REQUEST }

    public enum DeliveryKind { KNOWN, FREE, UNKNOWN, PICKUP }

    public enum UnknownDeliveryReason { NOT_SPECIFIED, BY_AGREEMENT, ZONE_UNKNOWN }

    /** {@code KNOWN} with {@code cost}, {@code FREE}, {@code PICKUP} (D-38: a known zero by the café's choice), or {@code UNKNOWN} with {@code reason}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DeliveryCost(DeliveryKind kind, Money cost, UnknownDeliveryReason reason) {
    }

    /** {@code shortfall} only when the minimum is certainly not met. */
    public record MinimumOrderCheck(Tri met, Money shortfall) {
    }

    /**
     * {@code cartOfferId}: the cart line whose need this line covers; {@code need}, {@code purchased}: in the base unit,
     * null when the content of the offer is not known; {@code overbuy}: purchased minus need when above zero, else null;
     * {@code change}: null for the offer of the cart.
     */
    public record PlanLine(UUID offerId, UUID cartOfferId, BigDecimal quantity, Quantity need, Quantity purchased,
            Quantity overbuy, Money unitPrice, Money lineTotal, Change change) {
    }

    public record Part(UUID supplierId, boolean mine, List<PlanLine> lines, Money goodsTotal, DeliveryCost delivery,
            MinimumOrderCheck minimumOrder, Money total, List<Why> why) {
    }

    public record Clarification(ClarificationKind kind, UUID supplierId, UUID offerId) {
    }

    public record Excluded(UUID supplierId, Reason reason) {
    }

    public record Unmet(UUID cartOfferId, List<Reason> reasons) {
    }

    public record Totals(Money goodsKnown, Money deliveryKnown, Money total, int overbuyLines) {
    }

    /** {@code differenceFromAsIs}: this total minus the total of {@code AS_IS}; null when either is unknown or for AS_IS. */
    public record Plan(Kind kind, boolean feasible, List<Part> parts, int deliveriesCount, Totals totals, boolean confirmed,
            Money differenceFromAsIs, int replacements, List<Clarification> clarifications, List<Excluded> excluded,
            List<Unmet> unmet) {
    }

    public Plan plan(Kind kind) {
        return plans.stream().filter(plan -> plan.kind() == kind).findFirst().orElse(null);
    }

    public Plan asIs() {
        return plan(Kind.AS_IS);
    }
}
