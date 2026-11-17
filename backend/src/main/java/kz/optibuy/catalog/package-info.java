/**
 * Catalog: shared products and supplier offers (two different entities).
 * <p>
 * <b>Owns:</b> shared product (normalized item with category, characteristics and unit), supplier offer
 * (pack size, price per unit, availability, source and date of the information), matching, price list
 * imports, supplier documents, private café price lists.
 * <p>
 * <b>Exposes</b> (base package only): read-only views of products and offers for {@code procurement};
 * permission-aware queries that already apply the privacy rule (a private café price list is visible to
 * that café only).
 * <p>
 * <b>Extension point for later</b> ({@code B1-17}, {@code B2-06}): {@code SupplierRelationLookup} lives in
 * this package and tells whether a supplier is on a café's list. {@code relationships} implements it, so
 * {@code catalog} never depends on {@code relationships}. The adapter must use a narrow read service of
 * this module, not the facade that calls the lookup: that would be a cycle between beans.
 * <p>
 * <b>May depend on:</b> {@code identity}, {@code supplier}, {@code delivery}, {@code reference},
 * {@code files}, {@code shared}.
 * <p>
 * Implemented so far (M-02): the product list and the product card of a café ({@code api}, {@code service},
 * {@code persistence}); M-03 (café side): the offers of a product, one offer, the supplier list and profile, the offers
 * of a supplier and its documents (always empty in the MVP week, D-27), read through {@code OfferQueries}. M-08 exposes
 * {@code CatalogOfferLookup}: the offers a café may see, with a ready snapshot, for the calculation of {@code procurement}. M-04: the price list import of an operator for suppliers that nobody manages
 * ({@code AdminPriceImportController}, {@code PriceImports}, the engine in {@code imports}) and, in the profile
 * {@code demo} only, the demo base ({@code demo.DemoDataLoader}). Offers, suppliers and the rest: see
 * {@code docs/architecture/backend.md}.
 */
@ApplicationModule(displayName = "Catalog", allowedDependencies = {"identity", "supplier", "delivery", "reference", "files", "staff", "shared"})
package kz.optibuy.catalog;

import org.springframework.modulith.ApplicationModule;
