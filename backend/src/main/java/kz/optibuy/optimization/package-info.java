/**
 * Optimization: the solver that calculates feasible purchase variants.
 * <p>
 * <b>Exposes</b> (this package only): immutable input and output records of the solver, from
 * {@code B2-01}, and one entry point to call it, from {@code B2-02}. Spring Modulith shows other modules
 * nothing but this package.
 * <p>
 * <b>Internal:</b> {@code optimization.engine}, the algorithm. It is plain Java without Spring and
 * persistence, which {@code ArchitectureRulesTests} enforces.
 * <p>
 * <b>May depend on:</b> {@code shared} only. {@code procurement} assembles the input and calls the solver;
 * this module knows nothing about carts, catalog or delivery ({@code A-3}). How stored calculations
 * are kept is settled in {@code B2-05}.
 * <p>
 * Not implemented yet. The detailed contract is in {@code docs/architecture/backend.md}.
 */
@ApplicationModule(displayName = "Optimization", allowedDependencies = "shared")
package kz.optibuy.optimization;

import org.springframework.modulith.ApplicationModule;
