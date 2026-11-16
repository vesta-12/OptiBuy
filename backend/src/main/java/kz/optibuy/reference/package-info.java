/**
 * Reference data: the dictionaries other modules point at.
 * <p>
 * <b>Owns:</b> categories and their characteristics, delivery zones, document types and the documents
 * required per category.
 * <p>
 * <b>Exposes</b> (base package only): read-only views of this data.
 * <p>
 * <b>May depend on:</b> {@code staff}, {@code shared}.
 * <p>
 * Not implemented yet. See {@code docs/architecture/backend-plan.md} (section 3.2) and {@code docs/api/}.
 */
@ApplicationModule(displayName = "Reference data", allowedDependencies = {"staff", "shared"})
package kz.optibuy.reference;

import org.springframework.modulith.ApplicationModule;
