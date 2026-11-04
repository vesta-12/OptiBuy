/**
 * Supplier: the supplier profile, independent of whether an organization manages it.
 * <p>
 * <b>Owns:</b> supplier profiles, their contacts, verification requests and profile claims.
 * <p>
 * <b>Exposes</b> (base package only): the supplier directory (organization to profile, profile to
 * reference data about a supplier) for the modules above it.
 * <p>
 * <b>May depend on:</b> {@code identity}, {@code reference}, {@code files}, {@code shared}.
 * <p>
 * Not implemented yet. The detailed contract is in {@code docs/architecture/backend.md}.
 */
@ApplicationModule(displayName = "Supplier", allowedDependencies = {"identity", "reference", "files", "shared"})
package kz.optibuy.supplier;

import org.springframework.modulith.ApplicationModule;
