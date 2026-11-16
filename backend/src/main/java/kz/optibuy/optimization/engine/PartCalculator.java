package kz.optibuy.optimization.engine;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import kz.optibuy.optimization.SolverInput.DeliveryRule;
import kz.optibuy.optimization.SolverInput.MinimumOrderRule;
import kz.optibuy.optimization.SolverInput.OfferInput;
import kz.optibuy.optimization.SolverInput.SupplierInput;
import kz.optibuy.optimization.SolverResult.DeliveryCost;
import kz.optibuy.optimization.SolverResult.DeliveryKind;
import kz.optibuy.optimization.SolverResult.LineResult;
import kz.optibuy.optimization.SolverResult.MinimumOrderCheck;
import kz.optibuy.optimization.SolverResult.SupplierPartResult;
import kz.optibuy.optimization.SolverResult.UnknownDeliveryReason;
import kz.optibuy.optimization.SolverResult.UnknownPart;
import kz.optibuy.shared.measure.Tri;
import kz.optibuy.shared.money.Money;

/** Goods, delivery, minimum order and what is unknown, for the lines one supplier gets. Unknown is never zero. */
final class PartCalculator {

    private PartCalculator() { }

    static SupplierPartResult build(SupplierInput supplier, List<Option> options) {
        List<LineResult> lines = new ArrayList<>();
        Money goodsKnown = Money.zero(Money.KZT);
        boolean goodsComplete = true;
        boolean unavailable = false;
        for (Option option : options) {
            boolean confirmed = option.offer().availability().equals(OfferInput.AVAIL_CONFIRMED);
            unavailable |= !confirmed;
            if (option.cost() == null) {
                goodsComplete = false;
            } else {
                goodsKnown = goodsKnown.add(option.cost());
            }
            lines.add(new LineResult(option.item().itemId(), option.offer().offerId(), option.packs(),
                    option.purchased(), option.item().need(), option.overbuy(), OptionBuilder.overbuyCost(option),
                    option.cost(), confirmed));
        }
        Money goodsTotal = goodsComplete ? goodsKnown : null;

        DeliveryCost delivery = delivery(supplier, goodsKnown, goodsComplete);
        MinimumOrderCheck minimum = minimumOrder(supplier.minimumOrder(), goodsKnown, goodsComplete, delivery);

        Set<UnknownPart> unknown = EnumSet.noneOf(UnknownPart.class);
        if (!goodsComplete) {
            unknown.add(UnknownPart.PRICE);
        }
        if (delivery.kind() == DeliveryKind.UNKNOWN) {
            unknown.add(UnknownPart.DELIVERY);
        }
        if (unavailable) {
            unknown.add(UnknownPart.AVAILABILITY);
        }
        if (minimum.met() == Tri.UNKNOWN) {
            unknown.add(UnknownPart.MINIMUM_ORDER);
        }
        Money total = unknown.isEmpty() ? goodsKnown.add(deliveryKnown(delivery)) : null;
        return new SupplierPartResult(supplier.supplierId(), lines, goodsTotal, goodsKnown, delivery, minimum, total,
                List.copyOf(unknown));
    }

    static Money deliveryKnown(DeliveryCost delivery) {
        return delivery.kind() == DeliveryKind.KNOWN ? delivery.cost() : Money.zero(Money.KZT);
    }

    private static DeliveryCost delivery(SupplierInput supplier, Money goodsKnown, boolean goodsComplete) {
        if (supplier.zoneCoverage() == Tri.UNKNOWN) {
            return unknown(UnknownDeliveryReason.ZONE_UNKNOWN);
        }
        return switch (supplier.delivery()) {
            case DeliveryRule.Fixed fixed -> new DeliveryCost(DeliveryKind.KNOWN, fixed.cost(), null);
            case DeliveryRule.Free free -> new DeliveryCost(DeliveryKind.FREE, null, null);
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

    private static DeliveryCost unknown(UnknownDeliveryReason reason) {
        return new DeliveryCost(DeliveryKind.UNKNOWN, null, reason);
    }

    private static MinimumOrderCheck minimumOrder(MinimumOrderRule rule, Money goodsKnown, boolean goodsComplete,
            DeliveryCost delivery) {
        return switch (rule) {
            case MinimumOrderRule.None none -> new MinimumOrderCheck(Tri.YES, null, null);
            case MinimumOrderRule.Unknown unspecified -> new MinimumOrderCheck(Tri.UNKNOWN, null, null);
            case MinimumOrderRule.Amount amount -> {
                boolean deliveryCounts = amount.includesDelivery() == Tri.YES;
                boolean deliveryKnown = delivery.kind() != DeliveryKind.UNKNOWN;
                // what is certainly there; an unknown part can only add to it
                Money atLeast = deliveryCounts && deliveryKnown ? goodsKnown.add(deliveryKnown(delivery)) : goodsKnown;
                boolean exact = goodsComplete && (amount.includesDelivery() == Tri.NO || (deliveryCounts && deliveryKnown));
                if (atLeast.compareTo(amount.minimum()) >= 0) {
                    yield new MinimumOrderCheck(Tri.YES, amount.minimum(), null);
                }
                if (exact) {
                    yield new MinimumOrderCheck(Tri.NO, amount.minimum(), amount.minimum().subtract(atLeast));
                }
                yield new MinimumOrderCheck(Tri.UNKNOWN, amount.minimum(), null);
            }
        };
    }
}
