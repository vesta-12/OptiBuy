/**
 * Procurement: the cart of a branch and everything that follows from it (D-33).
 * <p>
 * <b>Owns:</b> the active cart of a branch with its lines (an offer of a supplier and a quantity of sale units), the preview
 * and the checkout of the cart, the purchase created from it, sub-orders (one per supplier) with their user-marked statuses,
 * prepared requests, saved purchases ("saved baskets"), repeat into the cart.
 * <p>
 * <b>Exposes</b> (base package only): the purchase and sub-order identifiers needed by other modules.
 * D-40: {@code CartLineAdded} (event) and {@code PurchaseStatistics} (read-only numbers for {@code analytics}).
 * <p>
 * <b>Implements for later</b> ({@code B4-02}): {@code relationships.PurchaseFacts}.
 * <p>
 * <b>May depend on:</b> every module except {@code files}.
 * <p>
 * Implemented: D-33 (cart, plans {@code AS_IS} and {@code FEWER_DELIVERIES} from {@code optimization}, checkout, purchases,
 * marks, history, saved, repeat). The old need, calculation of variants, revise and requests about open items were removed;
 * purchases made before D-33 are read as {@code LEGACY}. The detailed contract is in {@code docs/architecture/backend.md}.
 */
@ApplicationModule(displayName = "Procurement", allowedDependencies = {"identity", "supplier", "catalog", "delivery", "relationships", "reference", "optimization", "shared"})
package kz.optibuy.procurement;

import org.springframework.modulith.ApplicationModule;
