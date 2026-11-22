package kz.optibuy.optimization.engine;

import kz.optibuy.optimization.DeliveryRule;
import kz.optibuy.optimization.MinimumOrderRule;
import kz.optibuy.optimization.OptimizerResult.DeliveryCost;
import kz.optibuy.optimization.OptimizerResult.DeliveryKind;
import kz.optibuy.optimization.OptimizerResult.MinimumOrderCheck;
import kz.optibuy.optimization.OptimizerResult.UnknownDeliveryReason;
import kz.optibuy.shared.measure.Tri;
import kz.optibuy.shared.money.Money;

/** Delivery cost and minimum order of one supplier part. Unknown is never zero, free or met. */
final class DeliveryMath {

    private DeliveryMath() { }

    static DeliveryCost delivery(DeliveryRule rule, Tri coverage, Money goodsKnown, boolean goodsComplete) {
        if (coverage != Tri.YES) {
            // not known to be served (or not served at all): the cost is not known
            return unknown(UnknownDeliveryReason.ZONE_UNKNOWN);
        }
        return switch (rule) {
            case DeliveryRule.Fixed fixed -> new DeliveryCost(DeliveryKind.KNOWN, fixed.cost(), null);
            case DeliveryRule.Free free -> new DeliveryCost(DeliveryKind.FREE, null, null);
            case DeliveryRule.Pickup pickup -> new DeliveryCost(DeliveryKind.PICKUP, null, null);
            case DeliveryRule.FreeFrom from -> {
                if (goodsKnown.compareTo(from.threshold()) >= 0) {
                    // an unknown price can only add to the goods, so the threshold is reached either way
                    yield new DeliveryCost(DeliveryKind.FREE, null, null);
                }
                if (goodsComplete && from.otherwise() != null) {
                    yield new DeliveryCost(DeliveryKind.KNOWN, from.otherwise(), null);
                }
                yield unknown(UnknownDeliveryReason.NOT_SPECIFIED);
            }
            case DeliveryRule.ByAgreement agreement -> unknown(UnknownDeliveryReason.BY_AGREEMENT);
            case DeliveryRule.Unknown unspecified -> unknown(UnknownDeliveryReason.NOT_SPECIFIED);
        };
    }

    static Money deliveryKnown(DeliveryCost delivery) {
        return delivery.kind() == DeliveryKind.KNOWN ? delivery.cost() : Money.zero(Money.KZT);
    }

    static MinimumOrderCheck minimumOrder(MinimumOrderRule rule, Money goodsKnown, boolean goodsComplete, DeliveryCost delivery) {
        return switch (rule) {
            case MinimumOrderRule.None none -> new MinimumOrderCheck(Tri.YES, null);
            case MinimumOrderRule.Unknown unspecified -> new MinimumOrderCheck(Tri.UNKNOWN, null);
            case MinimumOrderRule.Amount amount -> {
                boolean deliveryCounts = amount.includesDelivery() == Tri.YES;
                boolean deliveryKnown = delivery.kind() != DeliveryKind.UNKNOWN;
                // what is certainly there; an unknown part can only add to it
                Money atLeast = deliveryCounts && deliveryKnown ? goodsKnown.add(deliveryKnown(delivery)) : goodsKnown;
                boolean exact = goodsComplete && (amount.includesDelivery() == Tri.NO || (deliveryCounts && deliveryKnown));
                if (atLeast.compareTo(amount.minimum()) >= 0) {
                    yield new MinimumOrderCheck(Tri.YES, null);
                }
                if (exact) {
                    yield new MinimumOrderCheck(Tri.NO, amount.minimum().subtract(atLeast));
                }
                yield new MinimumOrderCheck(Tri.UNKNOWN, null);
            }
        };
    }

    private static DeliveryCost unknown(UnknownDeliveryReason reason) {
        return new DeliveryCost(DeliveryKind.UNKNOWN, null, reason);
    }
}
