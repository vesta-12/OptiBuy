/**
 * Procurement: purchase requirements and everything that follows from them.
 * <p>
 * <b>Owns:</b> the requirement (cart) of a café branch and its items, assembling calculation input and
 * running calculations, the purchase created from a cart, sub-orders (one per supplier) with their
 * user-marked statuses, prepared requests, reports.
 * <p>
 * <b>Exposes</b> (base package only): the purchase and sub-order identifiers needed by other modules.
 * <p>
 * <b>Implements for later</b> ({@code B4-02}): {@code relationships.PurchaseFacts}.
 * <p>
 * <b>May depend on:</b> every module except {@code files}.
 * <p>
 * Not implemented yet. The detailed contract is in {@code docs/architecture/backend.md}.
 */
@ApplicationModule(displayName = "Procurement", allowedDependencies = {"identity", "supplier", "catalog", "delivery", "relationships", "reference", "optimization", "shared"})
package kz.optibuy.procurement;

import org.springframework.modulith.ApplicationModule;
