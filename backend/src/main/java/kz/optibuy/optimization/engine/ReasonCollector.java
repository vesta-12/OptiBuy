package kz.optibuy.optimization.engine;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import kz.optibuy.optimization.SolverResult.Reason;
import kz.optibuy.optimization.SolverResult.ReasonCode;
import kz.optibuy.optimization.SolverResult.Suggestion;

/**
 * Collects why things did not fit. Candidates are recorded freely while the solver works; only those that
 * explain an item the best variant does not cover are reported, merged by code, so the user sees causes,
 * not noise from every rejected supplier.
 */
final class ReasonCollector {

    private record Key(ReasonCode code, Suggestion suggestion) { }

    private record Candidate(Set<UUID> items, Set<UUID> suppliers) { }

    private final Map<Key, List<Candidate>> candidates = new LinkedHashMap<>();

    void add(ReasonCode code, Suggestion suggestion, Collection<UUID> itemIds, Collection<UUID> supplierIds) {
        candidates.computeIfAbsent(new Key(code, suggestion), k -> new ArrayList<>())
                .add(new Candidate(new LinkedHashSet<>(itemIds), new LinkedHashSet<>(supplierIds)));
    }

    boolean mentions(UUID itemId) {
        return candidates.values().stream().flatMap(List::stream).anyMatch(c -> c.items.contains(itemId));
    }

    /** Reasons about the given uncovered items only, merged by code, in a stable order. */
    List<Reason> reportFor(Set<UUID> uncovered) {
        List<Reason> reasons = new ArrayList<>();
        for (ReasonCode code : ReasonCode.values()) {
            for (Map.Entry<Key, List<Candidate>> entry : candidates.entrySet()) {
                if (entry.getKey().code != code) {
                    continue;
                }
                Set<UUID> items = new LinkedHashSet<>();
                Set<UUID> suppliers = new LinkedHashSet<>();
                for (Candidate candidate : entry.getValue()) {
                    boolean relevant = false;
                    for (UUID item : candidate.items) {
                        if (uncovered.contains(item)) {
                            items.add(item);
                            relevant = true;
                        }
                    }
                    if (relevant) {
                        suppliers.addAll(candidate.suppliers);
                    }
                }
                if (!items.isEmpty()) {
                    reasons.add(new Reason(code, sorted(items), sorted(suppliers), message(code), entry.getKey().suggestion));
                }
            }
        }
        return reasons;
    }

    private static List<UUID> sorted(Collection<UUID> ids) {
        return ids.stream().sorted().toList();
    }

    /** A neutral English text; the API layer localises by the code. */
    private static String message(ReasonCode code) {
        return switch (code) {
            case NO_OFFERS_FOR_ITEM -> "No supplier has an offer for this item";
            case ZONE_NOT_COVERED -> "The supplier does not deliver to the delivery zone";
            case DELIVERY_DATE_UNREACHABLE -> "The supplier cannot deliver by the desired date";
            case OVERBUY_NOT_ALLOWED -> "Packs do not match the need exactly and extra volume is not allowed";
            case OVERBUY_LIMIT_EXCEEDED -> "Packs exceed the need by more than the allowed extra volume";
            case BRAND_REQUIREMENT -> "No offer matches the required brand";
            case MINIMUM_ORDER_NOT_MET -> "The supplier's minimum order is not reached";
            case MAX_SUPPLIERS_EXCEEDED -> "Covering these items needs more suppliers than allowed";
            case SUPPLIER_EXCLUDED -> "The supplier is excluded";
            case OUT_OF_STOCK -> "The offer is out of stock";
        };
    }
}
