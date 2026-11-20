package kz.optibuy.optimization.engine;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import kz.optibuy.optimization.OptimizerInput;
import kz.optibuy.optimization.OptimizerInput.SupplierRules;
import kz.optibuy.optimization.OptimizerResult.Clarification;
import kz.optibuy.optimization.OptimizerResult.ClarificationKind;
import kz.optibuy.optimization.OptimizerResult.DeliveryCost;
import kz.optibuy.optimization.OptimizerResult.DeliveryKind;
import kz.optibuy.optimization.OptimizerResult.Excluded;
import kz.optibuy.optimization.OptimizerResult.Kind;
import kz.optibuy.optimization.OptimizerResult.MinimumOrderCheck;
import kz.optibuy.optimization.OptimizerResult.Part;
import kz.optibuy.optimization.OptimizerResult.Plan;
import kz.optibuy.optimization.OptimizerResult.PlanLine;
import kz.optibuy.optimization.OptimizerResult.Totals;
import kz.optibuy.optimization.OptimizerResult.Unmet;
import kz.optibuy.optimization.OptimizerResult.UnknownDeliveryReason;
import kz.optibuy.optimization.OptimizerResult.Why;
import kz.optibuy.optimization.engine.Pools.Option;
import kz.optibuy.optimization.engine.Pools.Pool;
import kz.optibuy.shared.measure.Quantity;
import kz.optibuy.shared.money.Money;

/**
 * Turns the offers chosen for the lines into a plan of the contract: one part for each supplier, with delivery and minimum order
 * counted by {@link DeliveryMath} (the one rule for every plan), the totals, what has to be clarified and why the part is there.
 * An unknown amount is never zero: a total that depends on one is null and the plan is not confirmed.
 */
final class Assembler {

    private Assembler() { }

    static Plan plan(Kind kind, OptimizerInput input, List<Option> chosen, List<Pool> pools, Plan asIs, List<Excluded> excluded) {
        Map<UUID, List<Option>> bySupplier = new LinkedHashMap<>();
        int replacements = 0;
        for (Option option : chosen) {
            bySupplier.computeIfAbsent(option.supplierId(), id -> new ArrayList<>()).add(option);
            replacements += option.change() == null ? 0 : 1;
        }
        List<Part> parts = new ArrayList<>();
        List<Clarification> clarifications = new ArrayList<>();
        Money goodsKnown = Money.zero(Money.KZT);
        Money deliveryKnown = Money.zero(Money.KZT);
        boolean totalKnown = true;
        int overbuyLines = 0;
        for (Map.Entry<UUID, List<Option>> entry : bySupplier.entrySet()) {
            SupplierRules rules = input.suppliers().getOrDefault(entry.getKey(), SupplierRules.unknown());
            Part part = part(kind, entry.getKey(), entry.getValue(), rules, input.mine().contains(entry.getKey()), pools);
            parts.add(part);
            for (PlanLine line : part.lines()) {
                if (line.lineTotal() != null) {
                    goodsKnown = goodsKnown.add(line.lineTotal());
                }
                overbuyLines += line.overbuy() == null ? 0 : 1;
            }
            deliveryKnown = deliveryKnown.add(DeliveryMath.deliveryKnown(part.delivery()));
            totalKnown &= part.total() != null;
            clarify(part, entry.getValue(), clarifications);
        }
        Money total = totalKnown ? goodsKnown.add(deliveryKnown) : null;
        boolean confirmed = total != null && clarifications.stream().noneMatch(c -> c.kind() != ClarificationKind.AVAILABILITY_UNKNOWN);
        Money difference = null;
        if (kind != Kind.AS_IS && asIs != null && total != null && asIs.totals().total() != null) {
            difference = total.subtract(asIs.totals().total());
        }
        return new Plan(kind, true, List.copyOf(parts), parts.size(), new Totals(goodsKnown, deliveryKnown, total, overbuyLines),
                confirmed, difference, replacements, List.copyOf(clarifications), List.copyOf(excluded), List.of());
    }

    /** A plan nobody can carry out: no parts, and for each line that cannot be covered, why. */
    static Plan infeasible(Kind kind, List<Excluded> excluded, List<Unmet> unmet) {
        Money zero = Money.zero(Money.KZT);
        return new Plan(kind, false, List.of(), 0, new Totals(zero, zero, null, 0), false, null, 0, List.of(), List.copyOf(excluded),
                List.copyOf(unmet));
    }

    private static Part part(Kind kind, UUID supplierId, List<Option> options, SupplierRules rules, boolean mine, List<Pool> pools) {
        List<PlanLine> lines = new ArrayList<>();
        Money goodsKnown = Money.zero(Money.KZT);
        boolean complete = true;
        for (Option option : options) {
            lines.add(line(option));
            if (option.lineTotal() == null) {
                complete = false;
            } else {
                goodsKnown = goodsKnown.add(option.lineTotal());
            }
        }
        DeliveryCost delivery = DeliveryMath.delivery(rules.delivery(), rules.zoneCoverage(), goodsKnown, complete);
        MinimumOrderCheck minimum = DeliveryMath.minimumOrder(rules.minimumOrder(), goodsKnown, complete, delivery);
        boolean deliveryUnknown = delivery.kind() == DeliveryKind.UNKNOWN;
        Money total = complete && !deliveryUnknown ? goodsKnown.add(DeliveryMath.deliveryKnown(delivery)) : null;
        return new Part(supplierId, mine, List.copyOf(lines), complete ? goodsKnown : null, delivery, minimum, total,
                why(kind, options, pools, mine));
    }

    private static PlanLine line(Option option) {
        Quantity need = option.line().need();
        Quantity purchased = option.purchased();
        Quantity overbuy = need != null && purchased != null && purchased.compareAmountTo(need) > 0 ? purchased.subtract(need) : null;
        return new PlanLine(option.candidate().offerId(), option.line().offerId(), option.quantity(), need, purchased, overbuy,
                option.candidate().unitPrice(), option.lineTotal(), option.change());
    }

    /** Why the supplier is in the plan. {@code pools} is null for the plan as in the cart. */
    private static List<Why> why(Kind kind, List<Option> options, List<Pool> pools, boolean mine) {
        List<Why> why = new ArrayList<>();
        if (options.stream().allMatch(option -> option.change() == null)) {
            why.add(Why.AS_IN_CART);
        }
        if (pools != null) {
            boolean only = true;
            boolean cheapest = true;
            for (Option option : options) {
                Pool pool = pools.stream().filter(candidate -> candidate.line().offerId().equals(option.line().offerId())).findFirst().orElseThrow();
                only &= pool.admissible().size() == 1;
                cheapest &= pool.admissible().stream().allMatch(other -> option.tiyn() <= other.tiyn());
            }
            if (only) {
                why.add(Why.ONLY_OPTION);
            } else if (cheapest) {
                why.add(Why.CHEAPEST_FOR_LINES);
            } else {
                why.add(Why.SAVES_DELIVERY);
            }
        }
        if (mine) {
            why.add(Why.MY_SUPPLIER);
        }
        return why;
    }

    private static void clarify(Part part, List<Option> options, List<Clarification> into) {
        Set<Clarification> found = new LinkedHashSet<>(into);
        if (part.delivery().kind() == DeliveryKind.UNKNOWN) {
            boolean zone = part.delivery().reason() == UnknownDeliveryReason.ZONE_UNKNOWN;
            found.add(new Clarification(zone ? ClarificationKind.ZONE_UNKNOWN : ClarificationKind.DELIVERY_UNKNOWN, part.supplierId(), null));
        }
        if (part.minimumOrder().met() == kz.optibuy.shared.measure.Tri.UNKNOWN) {
            found.add(new Clarification(ClarificationKind.MINIMUM_UNKNOWN, part.supplierId(), null));
        }
        for (Option option : options) {
            UUID offerId = option.candidate().offerId();
            if ("UNKNOWN".equals(option.candidate().availability())) {
                found.add(new Clarification(ClarificationKind.AVAILABILITY_UNKNOWN, part.supplierId(), offerId));
            }
            if (option.candidate().unitPrice() == null) {
                found.add(new Clarification(ClarificationKind.PRICE_ON_REQUEST, part.supplierId(), offerId));
            }
        }
        into.clear();
        into.addAll(found);
    }
}
