/**
 * Procurement: cart (need), purchase and per-supplier sub-orders.
 * <p>
 * <b>Owns:</b> the cart of a café point, cart items, the purchase created from a cart,
 * sub-orders (one per supplier) with their user-marked statuses, prepared requests.
 * <p>
 * <b>Exposes</b> (base package only): the cart snapshot used by {@code optimization} and the
 * purchase/sub-order identifiers needed by other modules.
 * <p>
 * <b>May depend on:</b> {@code identity} (organization access), {@code catalog}, {@code delivery},
 * {@code optimization} (calculation result), {@code shared}.
 * <p>
 * Not implemented yet. The detailed contract is in {@code docs/architecture/backend.md}.
 */
@ApplicationModule(displayName = "Procurement",
        allowedDependencies = {"identity", "catalog", "delivery", "optimization", "shared"})
package kz.optibuy.procurement;

import org.springframework.modulith.ApplicationModule;
