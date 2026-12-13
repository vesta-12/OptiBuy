package kz.optibuy.optimization.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import com.google.ortools.Loader;
import com.google.ortools.sat.BoolVar;
import com.google.ortools.sat.CpModel;
import com.google.ortools.sat.CpSolver;
import com.google.ortools.sat.CpSolverStatus;
import com.google.ortools.sat.LinearArgument;
import com.google.ortools.sat.LinearExpr;
import com.google.ortools.sat.LinearExprBuilder;
import com.google.ortools.sat.Literal;

import kz.optibuy.optimization.DeliveryRule;
import kz.optibuy.optimization.MinimumOrderRule;
import kz.optibuy.optimization.OptimizerInput.SupplierRules;
import kz.optibuy.optimization.OptimizerResult.Kind;
import kz.optibuy.optimization.engine.Pools.Option;
import kz.optibuy.optimization.engine.Pools.Pool;
import kz.optibuy.shared.measure.Tri;

/**
 * The CP-SAT model of a plan (D-35). <b>One offer covers each line</b> (exactly one boolean per line is true); how many sale
 * units that takes is fixed by the need and the pack ({@link Pools}), so the model has no integer variables and stays small and
 * exact. The cost is in integer tiyn. A supplier is "used" when it serves a line; its delivery is a fixed cost, free from a
 * threshold of goods (a boolean says whether it is reached), free, or unknown (it adds nothing to the known total and the plan
 * is not confirmed). A supplier that is used must meet its minimum order whenever the minimum and what counts towards it are
 * known. The objective is lexicographic: each criterion is minimised in turn and then held, so the order is strict:
 * {@code CHEAPEST} and {@code MY_SUPPLIERS}: known total, number of suppliers, number of replaced lines, then the position of
 * the offers (so that equal plans come out the same way); {@code FEWER_DELIVERIES}: suppliers first, then the total.
 * <p>
 * Deterministic: one worker, a fixed seed, a fixed order of variables. Time limit 2 s for the whole plan: when it is hit, the
 * best plan found is kept and the result says the optimum is not proven.
 */
final class Chooser {

    static final double TIME_LIMIT_SECONDS = 2.0;
    private static final int SEED = 1;

    static {
        Loader.loadNativeLibraries();
    }

    /** {@code choice[i]}: the index of the option taken in pool {@code i}; null when there is no plan. */
    record Outcome(int[] choice, boolean proven) {
        boolean feasible() {
            return choice != null;
        }
    }

    private Chooser() { }

    /** What a supplier has to reach before it may be used, as far as it is known. */
    sealed interface Requirement {
        record None() implements Requirement { }

        /** The goods alone reach {@code amount} (tiyn). */
        record Goods(long amount) implements Requirement { }

        /** The goods and the delivery together reach {@code amount}. */
        record GoodsAndDelivery(long amount) implements Requirement { }

        /** The goods reach {@code amount} when the delivery is free (above the threshold; below it the delivery is unknown). */
        record GoodsWhenFree(long amount) implements Requirement { }
    }

    static Requirement requirement(SupplierRules rules) {
        if (!(rules.minimumOrder() instanceof MinimumOrderRule.Amount amount)) {
            return new Requirement.None();
        }
        long minimum = Pools.tiyn(amount.minimum());
        return switch (amount.includesDelivery()) {
            case NO -> new Requirement.Goods(minimum);
            case UNKNOWN -> new Requirement.None();
            case YES -> {
                if (rules.zoneCoverage() != Tri.YES) {
                    yield new Requirement.None();
                }
                yield switch (rules.delivery()) {
                    case DeliveryRule.Fixed fixed -> new Requirement.GoodsAndDelivery(minimum);
                    case DeliveryRule.Free free -> new Requirement.Goods(minimum);
                    case DeliveryRule.Pickup pickup -> new Requirement.Goods(minimum);
                    case DeliveryRule.FreeFrom from -> {
                        if (Pools.tiyn(from.threshold()) <= 0) {
                            yield new Requirement.Goods(minimum);
                        }
                        yield from.otherwise() != null ? new Requirement.GoodsAndDelivery(minimum) : new Requirement.GoodsWhenFree(minimum);
                    }
                    case DeliveryRule.ByAgreement agreement -> new Requirement.None();
                    case DeliveryRule.Unknown unspecified -> new Requirement.None();
                };
            }
        };
    }

    private record Pick(int pool, int option, BoolVar var) { }

    /**
     * @param enforceMinimum false only to find out whether the minimum orders are what makes a cart infeasible
     * @param costLimit the highest known total allowed, in tiyn (D-44); null for no limit
     */
    static Outcome choose(List<Pool> pools, Map<UUID, SupplierRules> rulesBySupplier, Kind kind, boolean enforceMinimum,
            Long costLimit) {
        CpModel model = new CpModel();
        List<List<Pick>> picks = new ArrayList<>();
        Map<UUID, List<Pick>> bySupplier = new TreeMap<>();
        for (int i = 0; i < pools.size(); i++) {
            List<Option> options = pools.get(i).admissible();
            if (options.isEmpty()) {
                return new Outcome(null, true);
            }
            List<Pick> row = new ArrayList<>();
            List<Literal> literals = new ArrayList<>();
            for (int j = 0; j < options.size(); j++) {
                Pick pick = new Pick(i, j, model.newBoolVar("x" + i + "_" + j));
                row.add(pick);
                literals.add(pick.var());
                bySupplier.computeIfAbsent(options.get(j).supplierId(), id -> new ArrayList<>()).add(pick);
            }
            model.addExactlyOne(literals);
            picks.add(row);
        }

        LinearExprBuilder total = LinearExpr.newBuilder();
        LinearExprBuilder suppliersUsed = LinearExpr.newBuilder();
        for (Map.Entry<UUID, List<Pick>> entry : bySupplier.entrySet()) {
            SupplierRules rules = rulesBySupplier.getOrDefault(entry.getKey(), SupplierRules.unknown());
            BoolVar used = model.newBoolVar("y_" + entry.getKey());
            LinearExprBuilder goodsBuilder = LinearExpr.newBuilder();
            List<Literal> any = new ArrayList<>();
            any.add(used.not());
            for (Pick pick : entry.getValue()) {
                model.addImplication(pick.var(), used);
                goodsBuilder.addTerm(pick.var(), pools.get(pick.pool()).admissible().get(pick.option()).tiyn());
                any.add(pick.var());
            }
            model.addBoolOr(any);
            LinearExpr goods = goodsBuilder.build();
            total.add(goods);
            suppliersUsed.add(used);

            // delivery
            LinearExprBuilder delivery = LinearExpr.newBuilder();
            BoolVar free = null;
            if (rules.zoneCoverage() == Tri.YES) {
                switch (rules.delivery()) {
                    case DeliveryRule.Fixed fixed -> delivery.addTerm(used, Pools.tiyn(fixed.cost()));
                    case DeliveryRule.FreeFrom from -> {
                        long threshold = Pools.tiyn(from.threshold());
                        if (threshold > 0) {
                            free = model.newBoolVar("free_" + entry.getKey());
                            model.addGreaterOrEqual(goods, threshold).onlyEnforceIf(free);
                            model.addLessOrEqual(goods, threshold - 1).onlyEnforceIf(free.not());
                            if (from.otherwise() != null) {
                                long below = Pools.tiyn(from.otherwise());
                                delivery.addTerm(used, below);
                                delivery.addTerm(free, -below);
                            }
                        }
                    }
                    case DeliveryRule.Free f -> { }
                    case DeliveryRule.Pickup p -> { }
                    case DeliveryRule.ByAgreement a -> { }
                    case DeliveryRule.Unknown u -> { }
                }
            }
            LinearExpr deliveryExpr = delivery.build();
            total.add(deliveryExpr);

            if (enforceMinimum) {
                switch (requirement(rules)) {
                    case Requirement.None none -> { }
                    case Requirement.Goods needed -> model.addGreaterOrEqual(goods, needed.amount()).onlyEnforceIf(used);
                    case Requirement.GoodsAndDelivery needed ->
                        model.addGreaterOrEqual(LinearExpr.newBuilder().add(goods).add(deliveryExpr), needed.amount()).onlyEnforceIf(used);
                    case Requirement.GoodsWhenFree needed -> {
                        if (free != null) {
                            model.addGreaterOrEqual(goods, needed.amount()).onlyEnforceIf(free);
                        }
                    }
                }
            }
        }

        LinearExprBuilder replaced = LinearExpr.newBuilder();
        LinearExprBuilder position = LinearExpr.newBuilder();
        for (List<Pick> row : picks) {
            for (Pick pick : row) {
                Option option = pools.get(pick.pool()).admissible().get(pick.option());
                if (option.change() != null) {
                    replaced.add(pick.var());
                }
                position.addTerm(pick.var(), option.rank());
            }
        }
        LinearExpr cost = total.build();
        LinearExpr count = suppliersUsed.build();
        if (costLimit != null) {
            model.addLessOrEqual(cost, costLimit);
        }
        List<LinearArgument> objectives = kind == Kind.FEWER_DELIVERIES
                ? List.of(count, cost, replaced.build(), position.build())
                : List.of(cost, count, replaced.build(), position.build());
        return solve(model, objectives, picks);
    }

    private static Outcome solve(CpModel model, List<LinearArgument> objectives, List<List<Pick>> picks) {
        CpSolver solver = new CpSolver();
        solver.getParameters().setNumWorkers(1).setRandomSeed(SEED).setLogSearchProgress(false);
        long deadline = System.nanoTime() + (long) (TIME_LIMIT_SECONDS * 1_000_000_000L);
        int[] best = null;
        boolean proven = true;
        for (LinearArgument objective : objectives) {
            double left = (deadline - System.nanoTime()) / 1e9;
            if (best != null && left < 0.02) {
                proven = false;
                break;
            }
            solver.getParameters().setMaxTimeInSeconds(Math.max(left, 0.05));
            model.minimize(objective);
            CpSolverStatus status = solver.solve(model);
            if (status != CpSolverStatus.OPTIMAL && status != CpSolverStatus.FEASIBLE) {
                // infeasible (nothing to choose) or no plan found in time: a later criterion can only repeat it
                return best == null ? new Outcome(null, status == CpSolverStatus.INFEASIBLE) : new Outcome(best, false);
            }
            proven &= status == CpSolverStatus.OPTIMAL;
            best = new int[picks.size()];
            for (int i = 0; i < picks.size(); i++) {
                for (Pick pick : picks.get(i)) {
                    if (solver.booleanValue(pick.var())) {
                        best[i] = pick.option();
                    }
                }
            }
            model.addLessOrEqual(objective, Math.round(solver.objectiveValue()));
        }
        return new Outcome(best, proven);
    }
}
