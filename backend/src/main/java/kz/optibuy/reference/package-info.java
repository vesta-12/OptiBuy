/**
 * Reference data: the dictionaries other modules point at.
 * <p>
 * <b>Owns:</b> categories and their characteristics, delivery zones, document types and the documents
 * required per category.
 * <p>
 * <b>Exposes</b> (base package only): read-only views of this data.
 * <p>
 * <b>May depend on:</b> {@code shared} only.
 * <p>
 * Not implemented yet. The detailed contract is in {@code docs/architecture/backend.md}.
 */
@ApplicationModule(displayName = "Reference data", allowedDependencies = "shared")
package kz.optibuy.reference;

import org.springframework.modulith.ApplicationModule;
