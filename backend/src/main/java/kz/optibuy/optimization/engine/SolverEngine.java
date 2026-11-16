package kz.optibuy.optimization.engine;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import kz.optibuy.optimization.SolverInput;
import kz.optibuy.optimization.SolverInput.NeedItem;
import kz.optibuy.optimization.SolverInput.SupplierInput;
import kz.optibuy.optimization.SolverResult;
import kz.optibuy.optimization.SolverResult.DifferenceFrom;
import kz.optibuy.optimization.SolverResult.LineResult;
import kz.optibuy.optimization.SolverResult.Outcome;
import kz.optibuy.optimization.SolverResult.ReasonCode;
import kz.optibuy.optimization.SolverResult.Strategy;
import kz.optibuy.optimization.SolverResult.SupplierPartResult;
import kz.optibuy.optimization.SolverResult.Suggestion;
import kz.optibuy.optimization.SolverResult.Totals;
import kz.optibuy.optimization.SolverResult.UnknownPart;
import kz.optibuy.optimization.SolverResult.VariantResult;
import kz.optibuy.shared.measure.Tri;
import kz.optibuy.shared.money.Money;

/**
 * The exact, deterministic search: every combination of up to {@value #MAX_SUBSET} suppliers is built, each
 * item goes to the cheapest offer among them, and the combinations are ranked. See {@code docs/architecture/backend.md}.
 * <p>
 * Never relaxes a constraint, never treats an unknown price, delivery or availability as zero, free or available.
 */
public final class SolverEngine {

    /** Largest number of suppliers in one variant that is searched. */
    static final int MAX_SUBSET = 6;
    /** Largest number of suppliers that enter the search. */
    static final int MAX_CANDIDATES = 14;

    private SolverEngine() { }

    /** A supplier that passed the filters, and whether the result with it is only preliminary. */
    private record Eligible(SupplierInput supplier, boolean uncertain) { }

    /** One feasible set of suppliers with its assignment and its ranking data. */
    private record Evaluation(
            List<UUID> supplierIds,
            List<SupplierPartResult> parts,
            Set<UUID> uncovered,
            int unknownCount,
            Money knownTotal,
            boolean preliminary) {
        int size() {
            return supplierIds.size();
        }
    }

    public static SolverResult solve(SolverInput input) {
        ReasonCollector reasons = new ReasonCollector();
        List<Eligible> eligible = eligibleSuppliers(input, reasons);

        // best option per (supplier, item); an item without one is not covered by that supplier
        Map<UUID, Map<UUID, Option>> options = new HashMap<>();
        for (Eligible e : eligible) {
            Map<UUID, Option> byItem = new HashMap<>();
            for (NeedItem item : input.items()) {
                if (item.productId() == null) {
                    continue;
                }
                Option best = OptionBuilder.best(item, e.supplier(), reasons);
                if (best != null) {
                    byItem.put(item.itemId(), best);
                }
            }
            if (!byItem.isEmpty()) {
                options.put(e.supplier().supplierId(), byItem);
            }
        }

        List<UUID> openItemIds = new ArrayList<>();
        Set<UUID> catalogItems = new LinkedHashSet<>();
        for (NeedItem item : input.items()) {
            boolean covered = item.productId() != null
                    && options.values().stream().anyMatch(byItem -> byItem.containsKey(item.itemId()));
            if (!covered) {
                openItemIds.add(item.itemId());
                if (item.productId() != null && !reasons.mentions(item.itemId())) {
                    reasons.add(ReasonCode.NO_OFFERS_FOR_ITEM, null, List.of(item.itemId()), List.of());
                }
            }
            if (item.productId() != null) {
                catalogItems.add(item.itemId());
            }
        }

        List<Eligible> candidates = eligible.stream()
                .filter(e -> options.containsKey(e.supplier().supplierId()))
                .toList();
        candidates = limitCandidates(candidates, options);
        Map<UUID, Eligible> eligibleById = new HashMap<>();
        candidates.forEach(c -> eligibleById.put(c.supplier().supplierId(), c));

        List<Evaluation> all = new ArrayList<>();
        int maxSize = Math.min(MAX_SUBSET, candidates.size());
        enumerate(candidates, maxSize, new ArrayList<>(), 0, subset ->
                evaluate(subset, input, options, reasons).ifPresent(all::add));

        Integer maxSuppliers = input.constraints().maxSuppliers();
        int allowed = maxSuppliers == null ? MAX_SUBSET : Math.min(maxSuppliers, MAX_SUBSET);
        List<Evaluation> usable = all.stream().filter(e -> e.size() <= allowed).toList();

        Evaluation best = usable.stream().min(SCORE).orElse(null);
        if (best != null && best.uncovered().size() == input.items().size()) {
            best = null; // covers nothing
        }
        Evaluation bestAny = all.stream().filter(e -> e.uncovered().size() < input.items().size()).min(SCORE).orElse(null);
        if (maxSuppliers != null && bestAny != null && (best == null || bestAny.uncovered().size() < best.uncovered().size())) {
            Set<UUID> gained = new LinkedHashSet<>(best == null ? allItemIds(input) : best.uncovered());
            gained.removeAll(bestAny.uncovered());
            reasons.add(ReasonCode.MAX_SUPPLIERS_EXCEEDED, Suggestion.RAISE_MAX_SUPPLIERS, gained, bestAny.supplierIds());
        }

        if (best == null) {
            return new SolverResult(Outcome.NO_FEASIBLE_OPTION, List.of(), reasons.reportFor(allItemIds(input)), openItemIds);
        }

        List<VariantResult> variants = variants(input, usable, best);
        Outcome outcome = best.uncovered().isEmpty() && best.unknownCount() == 0 && !best.preliminary()
                ? Outcome.COMPLETE : Outcome.PARTIAL;
        return new SolverResult(outcome, variants, reasons.reportFor(best.uncovered()), openItemIds);
    }

    // ---- eligibility -------------------------------------------------------------------------------------

    private static List<Eligible> eligibleSuppliers(SolverInput input, ReasonCollector reasons) {
        List<Eligible> result = new ArrayList<>();
        List<SupplierInput> ordered = input.suppliers().stream()
                .sorted(Comparator.comparing(SupplierInput::supplierId)).toList();
        for (SupplierInput supplier : ordered) {
            UUID id = supplier.supplierId();
            List<UUID> itemsWithOffers = input.items().stream()
                    .filter(item -> item.productId() != null
                            && supplier.offers().stream().anyMatch(o -> o.productId().equals(item.productId())))
                    .map(NeedItem::itemId).toList();
            if (input.constraints().excludedSupplierIds().contains(id)) {
                if (!itemsWithOffers.isEmpty()) {
                    reasons.add(ReasonCode.SUPPLIER_EXCLUDED, Suggestion.CHANGE_SUPPLIERS, itemsWithOffers, List.of(id));
                }
                continue;
            }
            if (SolverInput.Constraints.MODE_SELECTED_ONLY.equals(input.constraints().supplierMode())
                    && !input.constraints().selectedSupplierIds().contains(id)) {
                continue;
            }
            if (supplier.zoneCoverage() == Tri.NO) {
                if (!itemsWithOffers.isEmpty()) {
                    reasons.add(ReasonCode.ZONE_NOT_COVERED, null, itemsWithOffers, List.of(id));
                }
                continue;
            }
            boolean uncertain = supplier.zoneCoverage() == Tri.UNKNOWN;
            if (input.desiredDeliveryDate() != null) {
                if (supplier.leadTimeDays() == null) {
                    uncertain = true;
                } else if (input.today().plusDays(supplier.leadTimeDays()).isAfter(input.desiredDeliveryDate())) {
                    if (!itemsWithOffers.isEmpty()) {
                        reasons.add(ReasonCode.DELIVERY_DATE_UNREACHABLE, Suggestion.CHANGE_DATE, itemsWithOffers, List.of(id));
                    }
                    continue;
                }
            }
            result.add(new Eligible(supplier, uncertain));
        }
        return result;
    }

    /** Keeps the suppliers that can cover the most items (tie: cheaper known cost, then id). */
    private static List<Eligible> limitCandidates(List<Eligible> candidates, Map<UUID, Map<UUID, Option>> options) {
        if (candidates.size() <= MAX_CANDIDATES) {
            return candidates;
        }
        Comparator<Eligible> strength = Comparator
                .comparing((Eligible e) -> -options.get(e.supplier().supplierId()).size())
                .thenComparing(e -> options.get(e.supplier().supplierId()).values().stream()
                        .map(Option::cost).filter(c -> c != null)
                        .reduce(Money.zero(Money.KZT), Money::add))
                .thenComparing(e -> e.supplier().supplierId());
        return candidates.stream().sorted(strength).limit(MAX_CANDIDATES)
                .sorted(Comparator.comparing(e -> e.supplier().supplierId())).toList();
    }

    // ---- enumeration and evaluation ---------------------------------------------------------------------

    private static void enumerate(List<Eligible> candidates, int maxSize, List<Eligible> current, int from,
            java.util.function.Consumer<List<Eligible>> visit) {
        if (!current.isEmpty()) {
            visit.accept(List.copyOf(current));
        }
        if (current.size() == maxSize) {
            return;
        }
        for (int i = from; i < candidates.size(); i++) {
            current.add(candidates.get(i));
            enumerate(candidates, maxSize, current, i + 1, visit);
            current.remove(current.size() - 1);
        }
    }

    private static java.util.Optional<Evaluation> evaluate(List<Eligible> subset, SolverInput input,
            Map<UUID, Map<UUID, Option>> options, ReasonCollector reasons) {
        Map<UUID, List<Option>> bySupplier = new HashMap<>();
        Set<UUID> uncovered = new LinkedHashSet<>();
        for (NeedItem item : input.items()) {
            Option chosen = null;
            for (Eligible e : subset) {
                Option candidate = options.get(e.supplier().supplierId()).get(item.itemId());
                if (candidate != null && (chosen == null || Option.BEST_FIRST.compare(candidate, chosen) < 0)) {
                    chosen = candidate;
                }
            }
            if (chosen == null) {
                uncovered.add(item.itemId());
            } else {
                bySupplier.computeIfAbsent(chosen.supplier().supplierId(), k -> new ArrayList<>()).add(chosen);
            }
        }
        // a supplier with no lines means a smaller set does the same job
        if (bySupplier.size() != subset.size()) {
            return java.util.Optional.empty();
        }
        List<SupplierPartResult> parts = new ArrayList<>();
        boolean feasible = true;
        for (Eligible e : subset) {
            List<Option> lines = bySupplier.get(e.supplier().supplierId());
            SupplierPartResult part = PartCalculator.build(e.supplier(), lines);
            if (part.minimumOrder().met() == Tri.NO) {
                feasible = false;
                reasons.add(ReasonCode.MINIMUM_ORDER_NOT_MET, Suggestion.CHANGE_SUPPLIERS,
                        lines.stream().map(o -> o.item().itemId()).toList(), List.of(e.supplier().supplierId()));
            }
            parts.add(part);
        }
        if (!feasible) {
            return java.util.Optional.empty();
        }
        int unknownCount = parts.stream().mapToInt(p -> p.unknownParts().size()).sum();
        Money known = Money.zero(Money.KZT);
        for (SupplierPartResult part : parts) {
            known = known.add(part.goodsKnown()).add(PartCalculator.deliveryKnown(part.delivery()));
        }
        boolean preliminary = unknownCount > 0 || subset.stream().anyMatch(Eligible::uncertain);
        return java.util.Optional.of(new Evaluation(subset.stream().map(e -> e.supplier().supplierId()).toList(),
                parts, uncovered, unknownCount, known, preliminary));
    }

    /** Fewer uncovered items, fewer unknowns, lower known total, fewer suppliers, then ids. */
    private static final Comparator<Evaluation> SCORE = Comparator
            .comparingInt((Evaluation e) -> e.uncovered().size())
            .thenComparingInt(Evaluation::unknownCount)
            .thenComparing(Evaluation::knownTotal)
            .thenComparingInt(Evaluation::size)
            .thenComparing(e -> e.supplierIds().toString());

    // ---- variants ------------------------------------------------------------------------------------------

    private static List<VariantResult> variants(SolverInput input, List<Evaluation> usable, Evaluation lowest) {
        Map<Evaluation, EnumSet<Strategy>> chosen = new java.util.LinkedHashMap<>();
        if (SolverInput.Constraints.MODE_SELECTED_ONLY.equals(input.constraints().supplierMode())) {
            chosen.put(lowest, EnumSet.of(Strategy.SELECTED_SUPPLIERS_ONLY));
        } else {
            chosen.computeIfAbsent(lowest, k -> EnumSet.noneOf(Strategy.class)).add(Strategy.LOWEST_CONFIRMED_TOTAL);
            int fewestUncovered = lowest.uncovered().size();
            Evaluation fewest = usable.stream()
                    .filter(e -> e.uncovered().size() == fewestUncovered)
                    .min(Comparator.comparingInt(Evaluation::size).thenComparing(SCORE))
                    .orElse(lowest);
            chosen.computeIfAbsent(fewest, k -> EnumSet.noneOf(Strategy.class)).add(Strategy.FEWEST_SUPPLIERS);
        }
        UUID lowestId = variantId(lowest);
        List<VariantResult> result = new ArrayList<>();
        for (Map.Entry<Evaluation, EnumSet<Strategy>> entry : chosen.entrySet()) {
            result.add(toVariant(entry.getKey(), List.copyOf(entry.getValue()), lowest, lowestId));
        }
        return result;
    }

    private static VariantResult toVariant(Evaluation e, List<Strategy> strategies, Evaluation lowest, UUID lowestId) {
        Money goodsKnown = Money.zero(Money.KZT);
        Money deliveryKnown = Money.zero(Money.KZT);
        Money total = Money.zero(Money.KZT);
        Money overbuyCost = Money.zero(Money.KZT);
        Set<UnknownPart> unknown = EnumSet.noneOf(UnknownPart.class);
        for (SupplierPartResult part : e.parts()) {
            goodsKnown = goodsKnown.add(part.goodsKnown());
            deliveryKnown = deliveryKnown.add(PartCalculator.deliveryKnown(part.delivery()));
            total = total == null || part.total() == null ? null : total.add(part.total());
            unknown.addAll(part.unknownParts());
            for (LineResult line : part.lines()) {
                if (line.overbuy() != null) {
                    overbuyCost = overbuyCost == null || line.overbuyCost() == null ? null : overbuyCost.add(line.overbuyCost());
                }
            }
        }
        UUID id = variantId(e);
        DifferenceFrom difference = null;
        if (e != lowest && total != null && totalOf(lowest) != null) {
            difference = new DifferenceFrom(lowestId, total.subtract(totalOf(lowest)));
        }
        return new VariantResult(id, strategies, e.preliminary(), e.size(), e.parts(),
                new Totals(goodsKnown, deliveryKnown, total, overbuyCost), List.copyOf(unknown),
                e.uncovered().stream().sorted().toList(), difference);
    }

    private static Money totalOf(Evaluation e) {
        Money total = Money.zero(Money.KZT);
        for (SupplierPartResult part : e.parts()) {
            if (part.total() == null) {
                return null;
            }
            total = total.add(part.total());
        }
        return total;
    }

    /** The same assignment is always the same id, so a repeated calculation names its variants alike. */
    private static UUID variantId(Evaluation e) {
        StringBuilder key = new StringBuilder();
        e.parts().stream().flatMap(p -> p.lines().stream())
                .sorted(Comparator.comparing(LineResult::itemId))
                .forEach(l -> key.append(l.itemId()).append(':').append(l.offerId()).append(':').append(l.packs()).append(';'));
        return UUID.nameUUIDFromBytes(key.toString().getBytes());
    }

    private static Set<UUID> allItemIds(SolverInput input) {
        Set<UUID> ids = new LinkedHashSet<>();
        input.items().forEach(i -> ids.add(i.itemId()));
        return ids;
    }
}
