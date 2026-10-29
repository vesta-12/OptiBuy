/**
 * Catalog: shared products and supplier offers (two different entities).
 * <p>
 * <b>Owns:</b> shared product (normalized item with category, characteristics and unit),
 * supplier offer (pack size, price per unit, availability, source and date of the information),
 * categories, private café price lists.
 * <p>
 * <b>Exposes</b> (base package only): read-only views of products and offers for
 * {@code procurement} and {@code optimization}; permission-aware queries that already apply the
 * privacy rule (a private café price list is visible to that café only).
 * <p>
 * <b>May depend on:</b> {@code identity} (organization access checks), {@code shared}.
 * <p>
 * Not implemented yet. The detailed contract is in {@code docs/architecture/backend.md}.
 */
@ApplicationModule(displayName = "Catalog", allowedDependencies = {"identity", "shared"})
package kz.optibuy.catalog;

import org.springframework.modulith.ApplicationModule;
