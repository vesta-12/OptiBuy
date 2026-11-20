package kz.optibuy.optimization.engine;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

import kz.optibuy.optimization.OptimizerInput;
import kz.optibuy.optimization.OptimizerInput.Candidate;
import kz.optibuy.optimization.OptimizerInput.Line;
import kz.optibuy.optimization.OptimizerInput.SupplierRules;
import kz.optibuy.optimization.OptimizerResult.Change;
import kz.optibuy.optimization.OptimizerResult.Kind;
import kz.optibuy.optimization.OptimizerResult.Reason;
import kz.optibuy.shared.measure.Quantity;
import kz.optibuy.shared.measure.Tri;
import kz.optibuy.shared.money.Money;

/**
 * Which offers may cover which line (D-35): the rules of admissibility applied to every candidate, with the reason for each
 * one that falls out. An offer is admissible when the café may use it (visible, not absent, a known price), its supplier is not
 * blocked and delivers to the zone in time, a plan for "my suppliers" takes only the café's own, an alternative product needs
 * the permission and an unlocked line, and the pack can cover the need exactly (or, with the permission, with an overbuy).
 */
final class Pools {

    private static final BigDecimal MAX_UNITS = new BigDecimal("9999");

    /** Marks a pack that cannot cover the need exactly while an overbuy is not allowed. */
    private static final Option INEXACT = new Option(null, null, null, null, null, 0, null, 0);

    private Pools() { }

    /** One way to cover a line: this offer, this many sale units. {@code tiyn}: the line total in tiyn (0 when unknown). */
    record Option(Line line, Candidate candidate, BigDecimal quantity, Quantity purchased, Money lineTotal, long tiyn,
            Change change, int rank) {

        UUID supplierId() {
            return candidate.supplierId();
        }
    }

    record Removed(Candidate candidate, Reason reason) { }

    /** The admissible options of a line (sorted by offer id), and what fell out. */
    record Pool(Line line, List<Option> admissible, List<Removed> removed) { }

    /** The line exactly as in the cart, with its own offer; no rule is checked (the plan "as in the cart"). */
    static Option asInCart(OptimizerInput input, Line line) {
        Candidate own = own(input, line);
        if (own == null) {
            return null;
        }
        return option(line, own, line.quantity(), purchased(own, line.quantity()), 0);
    }

    static List<Pool> build(OptimizerInput input, Kind kind) {
        List<Pool> pools = new ArrayList<>();
        for (Line line : input.lines()) {
            List<Candidate> candidates = input.candidates().stream().filter(c -> c.lineOfferId().equals(line.offerId()))
                    .sorted(Comparator.comparing(Candidate::offerId)).toList();
            List<Option> admissible = new ArrayList<>();
            List<Removed> removed = new ArrayList<>();
            for (Candidate candidate : candidates) {
                Reason why = reason(input, kind, line, candidate);
                if (why != null) {
                    removed.add(new Removed(candidate, why));
                    continue;
                }
                Option option = fit(input, line, candidate, admissible.size());
                if (option == INEXACT) {
                    removed.add(new Removed(candidate, Reason.OVERBUY_NOT_ALLOWED));
                } else if (option != null) {
                    admissible.add(option);
                }
            }
            pools.add(new Pool(line, List.copyOf(admissible), List.copyOf(removed)));
        }
        return pools;
    }

    /** The first rule an offer breaks; null if none. */
    private static Reason reason(OptimizerInput input, Kind kind, Line line, Candidate candidate) {
        if (candidate.alternative()) {
            if (line.locked()) {
                return Reason.LOCKED_LINE;
            }
            if (!input.options().allowAlternatives()) {
                return Reason.ALTERNATIVES_NOT_ALLOWED;
            }
        }
        UUID supplier = candidate.supplierId();
        if (input.blocked().contains(supplier)) {
            return Reason.BLOCKED;
        }
        if (kind == Kind.MY_SUPPLIERS && !input.mine().contains(supplier)) {
            return Reason.NOT_MY_SUPPLIER;
        }
        SupplierRules rules = input.suppliers().getOrDefault(supplier, SupplierRules.unknown());
        if (rules.zoneCoverage() == Tri.NO) {
            return Reason.NO_DELIVERY_TO_ZONE;
        }
        LocalDate wanted = input.options().desiredDeliveryDate();
        if (wanted != null && rules.leadTimeDays() != null && input.today().plusDays(rules.leadTimeDays()).isAfter(wanted)) {
            return Reason.TOO_LATE_FOR_DATE;
        }
        if ("ABSENT".equals(candidate.availability())) {
            return Reason.ABSENT;
        }
        if (candidate.unitPrice() == null) {
            return Reason.PRICE_UNKNOWN;
        }
        return null;
    }

    /**
     * How many sale units of the offer cover the need: exactly, or (with the permission) the fewest that are not less, in whole
     * packs or in steps of a weighted offer not below its minimum. Null: the offer cannot be compared with the line (another
     * unit, unknown content) and is simply not a candidate; {@link #INEXACT}: the need is not met exactly.
     */
    private static Option fit(OptimizerInput input, Line line, Candidate candidate, int rank) {
        boolean own = candidate.offerId().equals(line.offerId());
        Quantity need = line.need();
        if (need == null) {
            // the content is not known: the line is only kept as it is
            return own ? option(line, candidate, line.quantity(), null, rank) : null;
        }
        Quantity content = candidate.contentPerUnit();
        if (content == null || content.unit() != need.unit() || !content.isPositive()) {
            return null;
        }
        BigDecimal per = content.value();
        BigDecimal inc = candidate.byWeight() && candidate.step() != null ? candidate.step() : BigDecimal.ONE;
        BigDecimal minimum = candidate.byWeight() && candidate.min() != null ? candidate.min().max(inc) : BigDecimal.ONE;
        BigDecimal exact = need.value().divide(per, 12, RoundingMode.HALF_UP);
        BigDecimal units;
        if (!input.options().allowOverbuy()) {
            boolean covers = exact.multiply(per).compareTo(need.value()) == 0 && exact.remainder(inc).signum() == 0
                    && exact.compareTo(minimum) >= 0;
            if (!covers) {
                return INEXACT;
            }
            units = exact.stripTrailingZeros();
        } else {
            units = exact.max(minimum).divide(inc, 0, RoundingMode.CEILING).multiply(inc);
            while (per.multiply(units).compareTo(need.value()) < 0) {
                units = units.add(inc);
            }
            units = units.stripTrailingZeros();
        }
        if (units.compareTo(MAX_UNITS) > 0 || units.scale() > 3) {
            return null;
        }
        Quantity purchased;
        try {
            purchased = new Quantity(per.multiply(units), content.unit());
        } catch (RuntimeException outOfLimits) {
            return null;
        }
        return option(line, candidate, units.scale() < 0 ? units.setScale(0) : units, purchased, rank);
    }

    private static Option option(Line line, Candidate candidate, BigDecimal quantity, Quantity purchased, int rank) {
        Money total = candidate.unitPrice() == null ? null : candidate.unitPrice().multiply(quantity, RoundingMode.HALF_UP);
        long tiyn = total == null ? 0 : tiyn(total);
        return new Option(line, candidate, quantity, purchased, total, tiyn, change(line, candidate), rank);
    }

    private static Quantity purchased(Candidate candidate, BigDecimal quantity) {
        if (candidate.contentPerUnit() == null) {
            return null;
        }
        try {
            return new Quantity(candidate.contentPerUnit().value().multiply(quantity), candidate.contentPerUnit().unit());
        } catch (RuntimeException outOfLimits) {
            return null;
        }
    }

    static Candidate own(OptimizerInput input, Line line) {
        return input.candidates().stream().filter(c -> c.lineOfferId().equals(line.offerId()) && c.offerId().equals(line.offerId()))
                .findFirst().orElse(null);
    }

    private static Change change(Line line, Candidate candidate) {
        if (candidate.offerId().equals(line.offerId())) {
            return null;
        }
        if (candidate.alternative()) {
            return Change.ALTERNATIVE;
        }
        return candidate.supplierId().equals(line.supplierId()) ? Change.PACK : Change.SUPPLIER;
    }

    static long tiyn(Money money) {
        return money.amount().setScale(2, RoundingMode.HALF_UP).movePointRight(2).longValueExact();
    }

    /** Suppliers named by the pools, with every reason that removed one of their offers. */
    static Map<UUID, Set<Reason>> removedBySupplier(List<Pool> pools) {
        Map<UUID, Set<Reason>> bySupplier = new TreeMap<>();
        for (Pool pool : pools) {
            for (Removed removed : pool.removed()) {
                bySupplier.computeIfAbsent(removed.candidate().supplierId(), id -> EnumSet.noneOf(Reason.class)).add(removed.reason());
            }
        }
        return bySupplier;
    }
}
