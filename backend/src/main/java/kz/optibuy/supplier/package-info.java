/**
 * Supplier: supplier profiles and the right to manage them.
 * <p>
 * <b>Owns:</b> supplier profiles, their contacts, verification requests and profile claims.
 * <p>
 * <b>Exposes</b> (base package only): the supplier directory for the modules above it. How a supplier
 * is identified is the proposal {@code A-2}, which is not decided yet.
 * <p>
 * <b>May depend on:</b> {@code identity}, {@code reference}, {@code files}, {@code shared}.
 * <p>
 * Not implemented yet. See {@code docs/architecture/backend-plan.md} (section 3.2) and {@code docs/api/}.
 */
@ApplicationModule(displayName = "Supplier", allowedDependencies = {"identity", "reference", "files", "staff", "shared"})
package kz.optibuy.supplier;

import org.springframework.modulith.ApplicationModule;
