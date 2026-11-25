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
 * {@code SupplierProfileViewed} and {@code OffersShown} (D-40): events after a successful read of a cafe, heard by {@code analytics}.
 * {@code VerifiedProductNames} (D-36): the names of the verified products with their categories, read-only, for the
 * classifier of {@code sourcing}.
 * <p>
 * <b>Relationships (D-35):</b> {@code catalog} depends on {@code relationships} (never the reverse): the marks of a café,
 * "my suppliers" and the black list, come from {@code relationships.SupplierMarksLookup}. They decide which suppliers' offers a
 * café sees ({@code service.SupplierScope}) and what {@code onlyMySuppliers} means. The old extension point
 * {@code SupplierRelationLookup} is dropped. {@code SimilarProductLookup} and {@code ProductSimilarity} (base package) give the
 * similar products of a product, for the product card and for the alternatives of the optimizer.
 * <p>
 * <b>May depend on:</b> {@code identity}, {@code supplier}, {@code delivery}, {@code reference},
 * {@code files}, {@code staff}, {@code relationships}, {@code shared}.
 * <p>
 * Implemented so far (M-02): the product list and the product card of a café ({@code api}, {@code service},
 * {@code persistence}); M-03 (café side): the offers of a product, one offer, the supplier list and profile, the offers
 * of a supplier and its documents (always empty in the MVP week, D-27), read through {@code OfferQueries}. M-08 exposes
 * {@code CatalogOfferLookup}: the offers a café may see, with a ready snapshot, for the calculation of {@code procurement}. M-04: the price list import of an operator for suppliers that nobody manages
 * ({@code AdminPriceImportController}, {@code PriceImports}, the engine in {@code imports}) and, in the profile
 * {@code demo} only, the demo base ({@code demo.DemoDataLoader}). Offers, suppliers and the rest: see
 * {@code docs/architecture/backend.md}.
 */
@ApplicationModule(displayName = "Catalog", allowedDependencies = {"identity", "supplier", "delivery", "reference", "files", "staff", "relationships", "shared"})
package kz.optibuy.catalog;

import org.springframework.modulith.ApplicationModule;
