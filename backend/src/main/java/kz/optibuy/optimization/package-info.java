/**
 * Optimization: the solver that calculates feasible purchase variants.
 * <p>
 * <b>Exposes</b> (this package only): {@link kz.optibuy.optimization.SolverInput} and
 * {@link kz.optibuy.optimization.SolverResult} (immutable records) and one entry point,
 * {@link kz.optibuy.optimization.Solver#solve}. Spring Modulith shows other modules nothing but this package.
 * <p>
 * <b>Internal:</b> {@code optimization.engine}, the algorithm. It is plain Java without Spring and
 * persistence, which {@code ArchitectureRulesTests} enforces.
 * <p>
 * <b>May depend on:</b> {@code shared} only. {@code procurement} assembles the input and calls the solver;
 * this module knows nothing about carts, catalog or delivery ({@code A-3}). How stored calculations
 * are kept is settled in {@code B2-05}.
 * <p>
 * Implemented (M-06/M-07): exact search over supplier sets of up to 6, whole packs, explicit overbuy consent,
 * unknown price/delivery/availability never taken as zero/free/available. The detailed contract is in
 * {@code docs/architecture/backend.md}.
 */
@ApplicationModule(displayName = "Optimization", allowedDependencies = "shared")
package kz.optibuy.optimization;

import org.springframework.modulith.ApplicationModule;
