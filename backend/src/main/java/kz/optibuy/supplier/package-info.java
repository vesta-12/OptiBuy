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
 * Implemented so far (M-03): the profile in the cabinet, and the directory ({@code SupplierDirectory}) with the cards. Verification and claims come later; see {@code docs/api/06-supplier.md}.
 */
@ApplicationModule(displayName = "Supplier", allowedDependencies = {"identity", "reference", "files", "staff", "shared"})
package kz.optibuy.supplier;

import org.springframework.modulith.ApplicationModule;
