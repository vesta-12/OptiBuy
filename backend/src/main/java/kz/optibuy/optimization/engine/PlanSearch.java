package kz.optibuy.optimization.engine;

import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import kz.optibuy.optimization.PlannerInput;
import kz.optibuy.optimization.PlannerInput.Candidate;
import kz.optibuy.optimization.PlannerInput.Line;
import kz.optibuy.optimization.PlannerInput.SupplierRules;
import kz.optibuy.optimization.PlannerResult;
import kz.optibuy.optimization.PlannerResult.DeliveryCost;
import kz.optibuy.optimization.PlannerResult.Kind;
import kz.optibuy.optimization.PlannerResult.MinimumOrderCheck;
import kz.optibuy.optimization.PlannerResult.Part;
import kz.optibuy.optimization.PlannerResult.Plan;
import kz.optibuy.optimization.PlannerResult.PlanLine;
import kz.optibuy.optimization.PlannerResult.Totals;
import kz.optibuy.shared.measure.Tri;
import kz.optibuy.shared.money.Money;

/**
 * The search of the plan "fewer deliveries": the smallest set of suppliers that covers every line, where a line may move
 * only to the same product with the same sale unit. The cart has a few suppliers, so the search is exhaustive over the sets
 * of one size after another; the candidates are capped so that it stays small. Equal size: the lower known total (goods and
 * known delivery), then more lines left with their own supplier, then the order of the supplier ids.
 */
public final class PlanSearch {

    /** More suppliers than this are not combined: the ones that serve most lines stay. */
    static final int MAX_POOL = 14;

    private PlanSearch() { }

    public static PlannerResult run(PlannerInput input) {
        Plan asIs = build(Kind.AS_IS, input, assignmentAsIs(input.lines()), null);
        if (input.lines().isEmpty()) {
            return new PlannerResult(asIs, null);
        }
        Plan fewer = fewerDeliveries(input, asIs);
        return new PlannerResult(asIs, fewer);
    }

    // ------------------------------------------------------------------------------------------------ as in the cart

    private static Map<UUID, Choice> assignmentAsIs(List<Line> lines) {
        Map<UUID, Choice> choices = new LinkedHashMap<>();
        for (Line line : lines) {
            choices.put(line.lineId(), new Choice(line.offerId(), line.supplierId(), line.unitPrice(), false));
        }
        return choices;
    }

    /** The offer a line is served by in a plan. */
    private record Choice(UUID offerId, UUID supplierId, Money unitPrice, boolean replaced) { }

    // ------------------------------------------------------------------------------------------------ fewer deliveries

    private static Plan fewerDeliveries(PlannerInput input, Plan asIs) {
        List<Line> lines = input.lines();
        Set<UUID> original = new LinkedHashSet<>();
        lines.forEach(line -> original.add(line.supplierId()));
        if (original.size() < 2) {
            return null;
        }
        // for each line: the offer each supplier could serve it with (the cheapest, the line itself for its own supplier)
        List<Map<UUID, Choice>> options = new ArrayList<>();
        Map<UUID, Integer> served = new HashMap<>();
        for (Line line : lines) {
            Map<UUID, Choice> byLine = new LinkedHashMap<>();
            byLine.put(line.supplierId(), new Choice(line.offerId(), line.supplierId(), line.unitPrice(), false));
            for (Candidate candidate : input.candidates()) {
                if (!movable(line, candidate)) {
                    continue;
                }
                Choice have = byLine.get(candidate.supplierId());
                if (have != null && (!have.replaced() || !cheaper(candidate, have))) {
                    continue;
                }
                byLine.put(candidate.supplierId(), new Choice(candidate.offerId(), candidate.supplierId(), candidate.unitPrice(), true));
            }
            options.add(byLine);
            byLine.keySet().forEach(supplier -> served.merge(supplier, 1, Integer::sum));
        }
        List<UUID> pool = new ArrayList<>(served.keySet());
        pool.sort(Comparator.<UUID>comparingInt(id -> original.contains(id) ? 0 : 1)
                .thenComparing(Comparator.<UUID>comparingInt(id -> -served.get(id))).thenComparing(Comparator.naturalOrder()));
        if (pool.size() > MAX_POOL) {
            pool = new ArrayList<>(pool.subList(0, MAX_POOL));
            pool.sort(Comparator.naturalOrder());
        } else {
            pool.sort(Comparator.naturalOrder());
        }

        for (int size = 1; size < original.size(); size++) {
            Plan best = null;
            int bestKept = -1;
            for (List<UUID> subset : subsets(pool, size)) {
                Map<UUID, Choice> assignment = assign(lines, options, new LinkedHashSet<>(subset));
                if (assignment == null) {
                    continue;
                }
                Plan plan = build(Kind.FEWER_DELIVERIES, input, assignment, asIs);
                int kept = (int) assignment.values().stream().filter(choice -> !choice.replaced()).count();
                if (best == null || better(plan, kept, best, bestKept)) {
                    best = plan;
                    bestKept = kept;
                }
            }
            if (best != null) {
                return best.deliveriesCount() < asIs.deliveriesCount() ? best : null;
            }
        }
        return null;
    }

    /** Same product, same sale unit, another supplier, in stock (not ABSENT), a known price, and not a zone it does not serve. */
    private static boolean movable(Line line, Candidate candidate) {
        return line.productId() != null && line.productId().equals(candidate.productId())
                && line.saleUnitKey() != null && line.saleUnitKey().equals(candidate.saleUnitKey())
                && !candidate.supplierId().equals(line.supplierId())
                && !"ABSENT".equals(candidate.availability())
                && candidate.unitPrice() != null
                && candidate.zoneCoverage() != Tri.NO;
    }

    private static boolean cheaper(Candidate candidate, Choice have) {
        int byPrice = candidate.unitPrice().compareTo(have.unitPrice());
        return byPrice < 0 || byPrice == 0 && candidate.offerId().compareTo(have.offerId()) < 0;
    }

    /** Each line goes to the cheapest supplier of the subset that can serve it; a tie keeps the own supplier. Null: not covered. */
    private static Map<UUID, Choice> assign(List<Line> lines, List<Map<UUID, Choice>> options, Set<UUID> subset) {
        Map<UUID, Choice> assignment = new LinkedHashMap<>();
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            Choice own = subset.contains(line.supplierId()) ? options.get(i).get(line.supplierId()) : null;
            Choice chosen = own;
            if (own == null || own.unitPrice() != null) {
                for (UUID supplier : subset) {
                    Choice choice = options.get(i).get(supplier);
                    if (choice == null || choice == own) {
                        continue;
                    }
                    if (chosen == null || choice.unitPrice().compareTo(chosen.unitPrice()) < 0) {
                        chosen = choice;
                    }
                }
            }
            if (chosen == null) {
                return null;
            }
            assignment.put(line.lineId(), chosen);
        }
        return assignment;
    }

    private static boolean better(Plan plan, int kept, Plan best, int bestKept) {
        Money total = knownTotal(plan);
        Money bestTotal = knownTotal(best);
        int byTotal = total.compareTo(bestTotal);
        if (byTotal != 0) {
            return byTotal < 0;
        }
        return kept > bestKept;
    }

    private static Money knownTotal(Plan plan) {
        return plan.totals().goodsKnown().add(plan.totals().deliveryKnown());
    }

    private static List<List<UUID>> subsets(List<UUID> pool, int size) {
        List<List<UUID>> result = new ArrayList<>();
        combine(pool, size, 0, new ArrayList<>(), result);
        return result;
    }

    private static void combine(List<UUID> pool, int size, int from, List<UUID> current, List<List<UUID>> result) {
        if (current.size() == size) {
            result.add(List.copyOf(current));
            return;
        }
        for (int i = from; i <= pool.size() - (size - current.size()); i++) {
            current.add(pool.get(i));
            combine(pool, size, i + 1, current, result);
            current.removeLast();
        }
    }

    // ------------------------------------------------------------------------------------------------ building a plan

    private static Plan build(Kind kind, PlannerInput input, Map<UUID, Choice> assignment, Plan asIs) {
        // parts in the order the suppliers first appear in the cart lines, then the new ones
        Map<UUID, List<PlanLine>> bySupplier = new LinkedHashMap<>();
        int replacements = 0;
        for (Line line : input.lines()) {
            Choice choice = assignment.get(line.lineId());
            Money lineTotal = choice.unitPrice() == null ? null : choice.unitPrice().multiply(line.quantity(), RoundingMode.HALF_UP);
            UUID from = choice.replaced() ? line.offerId() : null;
            replacements += choice.replaced() ? 1 : 0;
            bySupplier.computeIfAbsent(choice.supplierId(), id -> new ArrayList<>())
                    .add(new PlanLine(line.lineId(), choice.offerId(), from, line.quantity(), choice.unitPrice(), lineTotal));
        }
        List<Part> parts = new ArrayList<>();
        Money goodsKnown = Money.zero(Money.KZT);
        Money deliveryKnown = Money.zero(Money.KZT);
        boolean totalKnown = true;
        for (Map.Entry<UUID, List<PlanLine>> entry : bySupplier.entrySet()) {
            Part part = part(entry.getKey(), entry.getValue(), input.suppliers().getOrDefault(entry.getKey(), SupplierRules.unknown()));
            parts.add(part);
            for (PlanLine line : part.lines()) {
                if (line.lineTotal() != null) {
                    goodsKnown = goodsKnown.add(line.lineTotal());
                }
            }
            deliveryKnown = deliveryKnown.add(DeliveryMath.deliveryKnown(part.delivery()));
            totalKnown &= part.total() != null;
        }
        Money total = totalKnown ? goodsKnown.add(deliveryKnown) : null;
        Money difference = null;
        if (asIs != null && total != null && asIs.totals().total() != null) {
            difference = total.subtract(asIs.totals().total());
        }
        return new Plan(kind, List.copyOf(parts), parts.size(), new Totals(goodsKnown, deliveryKnown, total), difference, replacements);
    }

    private static Part part(UUID supplierId, List<PlanLine> lines, SupplierRules rules) {
        Money goodsKnown = Money.zero(Money.KZT);
        boolean complete = true;
        for (PlanLine line : lines) {
            if (line.lineTotal() == null) {
                complete = false;
            } else {
                goodsKnown = goodsKnown.add(line.lineTotal());
            }
        }
        DeliveryCost delivery = DeliveryMath.delivery(rules.delivery(), rules.zoneCoverage(), goodsKnown, complete);
        MinimumOrderCheck minimum = DeliveryMath.minimumOrder(rules.minimumOrder(), goodsKnown, complete, delivery);
        boolean deliveryUnknown = delivery.kind() == PlannerResult.DeliveryKind.UNKNOWN;
        Money total = complete && !deliveryUnknown ? goodsKnown.add(DeliveryMath.deliveryKnown(delivery)) : null;
        return new Part(supplierId, List.copyOf(lines), complete ? goodsKnown : null, delivery, minimum, total);
    }
}
