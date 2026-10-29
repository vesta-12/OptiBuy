/**
 * Optimization: calculation of feasible purchase variants.
 * <p>
 * <b>Owns:</b> calculation runs and their stored results (variants, explanation of the known total
 * cost, packs, constraints, unverified data, reasons why no feasible option exists).
 * <p>
 * <b>Exposes</b> (base package only): a calculation request/result contract. The result is
 * immutable and records the offers and conditions used, so a later price change never rewrites
 * a past calculation.
 * <p>
 * <b>May depend on:</b> {@code catalog} (offers), {@code delivery} (conditions),
 * {@code relationships} (allowed suppliers), {@code shared}. It must not depend on
 * {@code procurement}: the cart is passed in as input data.
 * <p>
 * Not implemented yet. The detailed contract is in {@code docs/architecture/backend.md}.
 */
@ApplicationModule(displayName = "Optimization", allowedDependencies = {"catalog", "delivery", "relationships", "shared"})
package kz.optibuy.optimization;

import org.springframework.modulith.ApplicationModule;
