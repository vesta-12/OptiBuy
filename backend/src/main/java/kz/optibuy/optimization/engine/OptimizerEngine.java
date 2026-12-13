package kz.optibuy.optimization.engine;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

import kz.optibuy.optimization.DeliveryRule;
import kz.optibuy.optimization.OptimizerInput;
import kz.optibuy.optimization.OptimizerInput.Line;
import kz.optibuy.optimization.OptimizerInput.SupplierRules;
import kz.optibuy.optimization.OptimizerResult;
import kz.optibuy.optimization.OptimizerResult.Excluded;
import kz.optibuy.optimization.OptimizerResult.Kind;
import kz.optibuy.optimization.OptimizerResult.MinimumOrderCheck;
import kz.optibuy.optimization.OptimizerResult.Part;
import kz.optibuy.optimization.OptimizerResult.Plan;
import kz.optibuy.optimization.OptimizerResult.Reason;
import kz.optibuy.optimization.OptimizerResult.Unmet;
import kz.optibuy.optimization.engine.Chooser.Requirement;
import kz.optibuy.optimization.engine.Pools.Option;
import kz.optibuy.optimization.engine.Pools.Pool;
import kz.optibuy.shared.measure.Tri;
import kz.optibuy.shared.money.Money;

/**
 * The optimizer of the checkout (D-35). The plan as in the cart takes the lines exactly as they are. The other three
 * ({@code CHEAPEST}, {@code FEWER_DELIVERIES}, {@code MY_SUPPLIERS}) are chosen by the CP-SAT model of {@link Chooser} among the
 * admissible offers of {@link Pools}; when there is no admissible combination the plan is infeasible and says, for every line it
 * cannot cover, why. A plan that costs more than the cart as it is is never offered (D-44): it is left out of the result.
 */
public final class OptimizerEngine {

    private static final List<Kind> SOLVED = List.of(Kind.CHEAPEST, Kind.FEWER_DELIVERIES, Kind.MY_SUPPLIERS);

    private OptimizerEngine() { }

    public static OptimizerResult asIs(OptimizerInput input) {
        return new OptimizerResult(List.of(asIsPlan(input)), Kind.AS_IS, List.of());
    }

    public static OptimizerResult optimize(OptimizerInput input) {
        Plan asIs = asIsPlan(input);
        List<Plan> plans = new ArrayList<>();
        plans.add(asIs);
        List<Kind> notProven = new ArrayList<>();
        for (Kind kind : SOLVED) {
            Plan plan = input.lines().isEmpty() ? withKind(asIs, kind) : solved(kind, input, asIs, notProven);
            if (!dearerThanCart(plan, asIs)) {
                plans.add(plan);
            }
        }
        notProven.removeIf(kind -> plans.stream().noneMatch(plan -> plan.kind() == kind));
        return new OptimizerResult(List.copyOf(plans), recommended(plans), List.copyOf(notProven));
    }

    /**
     * D-44: what is known of the plan already exceeds the known total of the cart. When the total of the cart is not known, nothing
     * can be said and the plan stays (an unknown amount is never taken for zero).
     */
    private static boolean dearerThanCart(Plan plan, Plan asIs) {
        Money cart = asIs.totals().total();
        return plan.feasible() && cart != null && known(plan).compareTo(cart) > 0;
    }

    private static Plan asIsPlan(OptimizerInput input) {
        List<Option> chosen = new ArrayList<>();
        for (Line line : input.lines()) {
            Option option = Pools.asInCart(input, line);
            if (option != null) {
                chosen.add(option);
            }
        }
        return Assembler.plan(Kind.AS_IS, input, chosen, null, null, List.of());
    }

    private static Plan withKind(Plan plan, Kind kind) {
        return new Plan(kind, plan.feasible(), plan.parts(), plan.deliveriesCount(), plan.totals(), plan.confirmed(), null,
                plan.replacements(), plan.clarifications(), plan.excluded(), plan.unmet());
    }

    private static Plan solved(Kind kind, OptimizerInput input, Plan asIs, List<Kind> notProven) {
        List<Pool> pools = Pools.build(input, kind);
        Map<UUID, SupplierRules> rules = input.suppliers();
        if (pools.stream().anyMatch(pool -> pool.admissible().isEmpty())) {
            return Assembler.infeasible(kind, excluded(input, pools, Set.of()), unmetWithoutOptions(pools));
        }
        Chooser.Outcome outcome = Chooser.choose(pools, rules, kind, true, null);
        if (!outcome.feasible()) {
            if (!outcome.proven()) {
                notProven.add(kind);
            }
            return Assembler.infeasible(kind, excluded(input, pools, Set.of()), unmetByMinimum(input, pools));
        }
        Plan plan = chosenPlan(kind, input, asIs, pools, outcome);
        if (kind == Kind.FEWER_DELIVERIES && dearerThanCart(plan, asIs)) {
            // the fewest suppliers cost more than the cart: the fewest among the plans that do not (the other kinds minimise the total)
            Chooser.Outcome within = Chooser.choose(pools, rules, kind, true, Pools.tiyn(asIs.totals().total()));
            if (within.feasible()) {
                outcome = within;
                plan = chosenPlan(kind, input, asIs, pools, outcome);
            }
        }
        if (!outcome.proven()) {
            notProven.add(kind);
        }
        return plan;
    }

    private static Plan chosenPlan(Kind kind, OptimizerInput input, Plan asIs, List<Pool> pools, Chooser.Outcome outcome) {
        List<Option> chosen = new ArrayList<>();
        for (int i = 0; i < pools.size(); i++) {
            chosen.add(pools.get(i).admissible().get(outcome.choice()[i]));
        }
        Set<UUID> used = new HashSet<>();
        chosen.forEach(option -> used.add(option.supplierId()));
        return Assembler.plan(kind, input, chosen, pools, asIs, excluded(input, pools, used));
    }

    // ------------------------------------------------------------------------------------------------ why not

    /** The lines that have no admissible offer, with the reasons that removed their offers. */
    private static List<Unmet> unmetWithoutOptions(List<Pool> pools) {
        List<Unmet> unmet = new ArrayList<>();
        for (Pool pool : pools) {
            if (pool.admissible().isEmpty()) {
                Set<Reason> reasons = EnumSet.noneOf(Reason.class);
                pool.removed().forEach(removed -> reasons.add(removed.reason()));
                unmet.add(new Unmet(pool.line().offerId(), List.copyOf(reasons)));
            }
        }
        return unmet;
    }

    /**
     * Every line has an offer, yet no combination works: the only rule left is the minimum order. The lines whose every offer is
     * of a supplier that can never reach its minimum are named; if there are none, the lines the cheapest plan without the
     * minimums gives to a supplier that falls short; if there are none either, all lines.
     */
    private static List<Unmet> unmetByMinimum(OptimizerInput input, List<Pool> pools) {
        Set<UUID> unreachable = unreachable(input, pools);
        List<Unmet> unmet = new ArrayList<>();
        for (Pool pool : pools) {
            if (pool.admissible().stream().allMatch(option -> unreachable.contains(option.supplierId()))) {
                unmet.add(new Unmet(pool.line().offerId(), List.of(Reason.MINIMUM_NOT_MET)));
            }
        }
        if (!unmet.isEmpty()) {
            return unmet;
        }
        Chooser.Outcome relaxed = Chooser.choose(pools, input.suppliers(), Kind.CHEAPEST, false, null);
        if (relaxed.feasible()) {
            List<Option> chosen = new ArrayList<>();
            for (int i = 0; i < pools.size(); i++) {
                chosen.add(pools.get(i).admissible().get(relaxed.choice()[i]));
            }
            Plan plan = Assembler.plan(Kind.CHEAPEST, input, chosen, pools, null, List.of());
            Set<UUID> short_ = new HashSet<>();
            for (Part part : plan.parts()) {
                MinimumOrderCheck check = part.minimumOrder();
                if (check.met() == Tri.NO) {
                    short_.add(part.supplierId());
                }
            }
            for (Option option : chosen) {
                if (short_.contains(option.supplierId())) {
                    unmet.add(new Unmet(option.line().offerId(), List.of(Reason.MINIMUM_NOT_MET)));
                }
            }
        }
        if (unmet.isEmpty()) {
            pools.forEach(pool -> unmet.add(new Unmet(pool.line().offerId(), List.of(Reason.MINIMUM_NOT_MET))));
        }
        return unmet;
    }

    /** Suppliers that have admissible offers but could not reach their minimum even with every line they can serve. */
    private static Set<UUID> unreachable(OptimizerInput input, List<Pool> pools) {
        Map<UUID, Long> goods = new TreeMap<>();
        for (Pool pool : pools) {
            Map<UUID, Long> best = new TreeMap<>();
            pool.admissible().forEach(option -> best.merge(option.supplierId(), option.tiyn(), Math::max));
            best.forEach((supplier, tiyn) -> goods.merge(supplier, tiyn, Long::sum));
        }
        Set<UUID> unreachable = new TreeSet<>();
        goods.forEach((supplier, tiyn) -> {
            SupplierRules rules = input.suppliers().getOrDefault(supplier, SupplierRules.unknown());
            boolean reaches = switch (Chooser.requirement(rules)) {
                case Requirement.None none -> true;
                case Requirement.GoodsWhenFree needed -> true;
                case Requirement.Goods needed -> tiyn >= needed.amount();
                case Requirement.GoodsAndDelivery needed -> tiyn + deliveryUpperBound(rules) >= needed.amount();
            };
            if (!reaches) {
                unreachable.add(supplier);
            }
        });
        return unreachable;
    }

    private static long deliveryUpperBound(SupplierRules rules) {
        return switch (rules.delivery()) {
            case DeliveryRule.Fixed fixed -> Pools.tiyn(fixed.cost());
            case DeliveryRule.FreeFrom from -> from.otherwise() == null ? 0 : Pools.tiyn(from.otherwise());
            default -> 0;
        };
    }

    /**
     * Suppliers that could have taken part but are not in the plan because of a rule: all their offers fell out (the reason with
     * the highest priority is named), or they could never reach their minimum order. A supplier that is simply not the best
     * choice is not listed.
     */
    private static List<Excluded> excluded(OptimizerInput input, List<Pool> pools, Set<UUID> used) {
        Map<UUID, Set<Reason>> removed = Pools.removedBySupplier(pools);
        Set<UUID> admissible = new HashSet<>();
        pools.forEach(pool -> pool.admissible().forEach(option -> admissible.add(option.supplierId())));
        Set<UUID> unreachable = pools.stream().anyMatch(pool -> pool.admissible().isEmpty()) ? Set.of() : unreachable(input, pools);
        Set<UUID> suppliers = new LinkedHashSet<>(removed.keySet());
        suppliers.addAll(admissible);
        List<Excluded> excluded = new ArrayList<>();
        for (UUID supplier : suppliers) {
            if (used.contains(supplier)) {
                continue;
            }
            if (!admissible.contains(supplier)) {
                excluded.add(new Excluded(supplier, removed.get(supplier).stream().min(Comparator.naturalOrder()).orElseThrow()));
            } else if (unreachable.contains(supplier)) {
                excluded.add(new Excluded(supplier, Reason.MINIMUM_NOT_MET));
            }
        }
        excluded.sort(Comparator.comparing(Excluded::supplierId));
        return excluded;
    }

    // ------------------------------------------------------------------------------------------------ recommended

    /** The feasible plan with the lowest confirmed total; with none confirmed, the lowest known total; ties go to the first. */
    private static Kind recommended(List<Plan> plans) {
        Plan best = lowest(plans.stream().filter(plan -> plan.feasible() && plan.confirmed()).toList());
        if (best == null) {
            best = lowest(plans.stream().filter(Plan::feasible).toList());
        }
        return best == null ? null : best.kind();
    }

    private static Plan lowest(List<Plan> plans) {
        Plan best = null;
        for (Plan plan : plans) {
            if (best == null || known(plan).compareTo(known(best)) < 0) {
                best = plan;
            }
        }
        return best;
    }

    private static Money known(Plan plan) {
        return plan.totals().goodsKnown().add(plan.totals().deliveryKnown());
    }
}
