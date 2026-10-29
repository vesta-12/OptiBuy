/**
 * Delivery: delivery zones, schedules, cost rules and restrictions of suppliers.
 * <p>
 * <b>Owns:</b> delivery zones, delivery windows and lead times, delivery cost rules,
 * minimum order amount and the way it is checked.
 * <p>
 * <b>Exposes</b> (base package only): the delivery conditions of a supplier for a delivery point
 * with an explicit "unknown / needs clarification" state (unknown delivery is never "free").
 * <p>
 * <b>May depend on:</b> {@code identity} (supplier organization access checks), {@code shared}.
 * <p>
 * Not implemented yet. The detailed contract is in {@code docs/architecture/backend.md}.
 */
@ApplicationModule(displayName = "Delivery", allowedDependencies = {"identity", "shared"})
package kz.optibuy.delivery;

import org.springframework.modulith.ApplicationModule;
