/**
 * Delivery: delivery terms and minimum order of suppliers. Delivery zones themselves belong to
 * {@code reference}.
 * <p>
 * <b>Owns:</b> delivery terms per zone, lead times, delivery cost rules, minimum order amount and the
 * way it is checked.
 * <p>
 * <b>Exposes</b> (base package only): the delivery conditions of a supplier for a delivery zone with an
 * explicit "unknown / needs clarification" state (unknown delivery is never "free").
 * <p>
 * <b>May depend on:</b> {@code identity}, {@code supplier}, {@code reference}, {@code shared}.
 * <p>
 * Not implemented yet. The detailed contract is in {@code docs/architecture/backend.md}.
 */
@ApplicationModule(displayName = "Delivery", allowedDependencies = {"identity", "supplier", "reference", "shared"})
package kz.optibuy.delivery;

import org.springframework.modulith.ApplicationModule;
