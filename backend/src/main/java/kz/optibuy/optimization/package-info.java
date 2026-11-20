/**
 * Optimization: the planner of a cart (D-33).
 * <p>
 * <b>Exposes</b> (this package only): {@link kz.optibuy.optimization.PlannerInput} and
 * {@link kz.optibuy.optimization.PlannerResult} (immutable records), the rules
 * ({@link kz.optibuy.optimization.DeliveryRule}, {@link kz.optibuy.optimization.MinimumOrderRule}) and one entry point,
 * {@link kz.optibuy.optimization.DeliveryPlanner#plan}. Spring Modulith shows other modules nothing but this package.
 * <p>
 * <b>Internal:</b> {@code optimization.engine}, the algorithm. It is plain Java without Spring and
 * persistence, which {@code ArchitectureRulesTests} enforces.
 * <p>
 * <b>May depend on:</b> {@code shared} only. {@code procurement} assembles the input and calls the planner;
 * this module knows nothing about carts, catalog or delivery ({@code A-3}).
 * <p>
 * Implemented (D-33): the plan "as in the cart" and the plan "fewer deliveries" (the smallest set of suppliers covering
 * every line, a line moves only to the same product with the same sale unit); unknown price, delivery and minimum order are
 * never taken for zero, free or met. The old calculation of variants was removed by D-33.
 */
@ApplicationModule(displayName = "Optimization", allowedDependencies = "shared")
package kz.optibuy.optimization;

import org.springframework.modulith.ApplicationModule;
