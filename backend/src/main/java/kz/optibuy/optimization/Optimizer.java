package kz.optibuy.optimization;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import kz.optibuy.optimization.engine.OptimizerEngine;

/**
 * The optimizer of a cart (D-35): the plan "as in the cart" and three plans found by a CP-SAT model (Google OR-Tools), which is
 * a mathematical solver, not a language model. A pure function of its input: the same input gives the same result. Unknown
 * price, delivery and minimum order are never taken for zero, free or met.
 */
public final class Optimizer {

    private static final Logger LOG = LoggerFactory.getLogger(Optimizer.class);

    private Optimizer() {
    }

    /** All four plans. */
    public static OptimizerResult optimize(OptimizerInput input) {
        OptimizerResult result = OptimizerEngine.optimize(input);
        if (!result.notProvenOptimal().isEmpty()) {
            LOG.warn("The optimizer stopped at the time limit; the best plan found is used, the optimum is not proven for {}",
                    result.notProvenOptimal());
        }
        return result;
    }

    /** Only the plan as in the cart (the cart screen needs nothing else). */
    public static OptimizerResult asIs(OptimizerInput input) {
        return OptimizerEngine.asIs(input);
    }
}
