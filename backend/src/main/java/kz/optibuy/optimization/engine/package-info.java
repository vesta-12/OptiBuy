/**
 * The algorithm of the optimizer: plain Java working on the records of {@code kz.optibuy.optimization}, with Google OR-Tools
 * (CP-SAT) as the solver.
 * <p>
 * No Spring, JPA, Hibernate, JDBC, HTTP or other application modules here;
 * {@code ArchitectureRulesTests} enforces it (OR-Tools is the one library allowed besides the JDK).
 */
package kz.optibuy.optimization.engine;
