/**
 * Reference data: the dictionaries other modules point at.
 * <p>
 * <b>Owns:</b> categories and their characteristics ({@code category.attribute_defs}), units and delivery zones.
 * <p>
 * <b>Exposes:</b> the read API ({@code GET /api/reference/categories}, units, delivery zones) and, in the base
 * package, the read-only views {@code CategoryDirectory} / {@code CategoryRef} and
 * {@code DeliveryZoneDirectory} / {@code DeliveryZoneRef} for other modules. Entities and repositories
 * stay in {@code persistence}.
 * <p>
 * <b>May depend on:</b> {@code staff}, {@code shared}.
 * <p>
 * See {@code docs/architecture/backend-plan.md} (section 3.2) and {@code docs/api/02-reference.md}.
 */
@ApplicationModule(displayName = "Reference data", allowedDependencies = {"staff", "shared"})
package kz.optibuy.reference;

import org.springframework.modulith.ApplicationModule;
