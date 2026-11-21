/**
 * Optimization: the optimizer of the checkout of a cart (D-35).
 * <p>
 * <b>Exposes</b> (this package only): {@link kz.optibuy.optimization.OptimizerInput} and
 * {@link kz.optibuy.optimization.OptimizerResult} (immutable records), the rules
 * ({@link kz.optibuy.optimization.DeliveryRule}, {@link kz.optibuy.optimization.MinimumOrderRule}) and one entry point,
 * {@link kz.optibuy.optimization.Optimizer}. Spring Modulith shows other modules nothing but this package.
 * <p>
 * <b>Internal:</b> {@code optimization.engine}: the rules of admissibility and the CP-SAT model (Google OR-Tools, a
 * mathematical solver, not an LLM). It is plain Java without Spring and persistence, which {@code ArchitectureRulesTests}
 * enforces; the only library it may use besides the JDK is OR-Tools.
 * <p>
 * <b>May depend on:</b> {@code shared} only. {@code procurement} assembles the input and calls the optimizer;
 * this module knows nothing about carts, catalog or delivery ({@code A-3}).
 * <p>
 * Implemented (D-35): the plan "as in the cart" and the plans {@code CHEAPEST}, {@code FEWER_DELIVERIES}, {@code MY_SUPPLIERS}
 * (any pack, any supplier, with permission an alternative product; overbuy only with permission; minimum order, free-delivery
 * threshold and lead time respected); unknown price, delivery and minimum order are never taken for zero, free or met.
 */
@ApplicationModule(displayName = "Optimization", allowedDependencies = "shared")
package kz.optibuy.optimization;

import org.springframework.modulith.ApplicationModule;
