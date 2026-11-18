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
 * Implemented so far ({@code M-05}): the need (cart) with its items and limits, {@code api}, {@code service},
 * {@code persistence}. {@code M-08}: calculations (the solver input is assembled from the database here, the result is a
 * stored snapshot). {@code M-09}: checkout of a variant, purchases with one sub-order per supplier, request texts, the user's
 * marks, history, repeat and revise, and the request about an open item. The detailed contract is
 * in {@code docs/architecture/backend.md}.
 */
@ApplicationModule(displayName = "Procurement", allowedDependencies = {"identity", "supplier", "catalog", "delivery", "relationships", "reference", "optimization", "shared"})
package kz.optibuy.procurement;

import org.springframework.modulith.ApplicationModule;
