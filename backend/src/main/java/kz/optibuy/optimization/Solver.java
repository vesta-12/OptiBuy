package kz.optibuy.optimization;

import kz.optibuy.optimization.engine.SolverEngine;

/**
 * The one entry point of the module. A pure function: no database, no clock, no randomness.
 * The algorithm is in {@code optimization.engine}.
 */
public final class Solver {

    private Solver() { }

    public static SolverResult solve(SolverInput input) {
        return SolverEngine.solve(input);
    }
}
