package kz.optibuy.optimization;

import kz.optibuy.optimization.engine.PlanSearch;

/**
 * The planner of a cart (D-33): the plan "as in the cart" and, when it has fewer deliveries, the plan "fewer deliveries".
 * Pure Java on the records of this package; the same input always gives the same result. A line moves only to the same
 * product with the same sale unit; unknown price, delivery and minimum order are never taken for zero, free or met.
 */
public final class DeliveryPlanner {

    private DeliveryPlanner() {
    }

    public static PlannerResult plan(PlannerInput input) {
        return PlanSearch.run(input);
    }
}
