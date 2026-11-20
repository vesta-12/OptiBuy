/**
 * Relationships: what a cafe thinks of the suppliers of the catalog.
 * <p>
 * <b>Owns:</b> the marks a cafe puts on suppliers of the catalog: "my supplier" and "blocked" ({@code D-35},
 * {@code supplier_mark}). Private suppliers, private contacts and cafe-specific terms ({@code D-15}) are still a plan.
 * <p>
 * <b>Exposes</b> (base package only): {@link kz.optibuy.relationships.SupplierMarksLookup}, the two sets of a cafe, for
 * {@code catalog} (filters, hidden suppliers), and later for {@code procurement} and {@code optimization}. It does not
 * check the access of a user: the caller has called {@code OrganizationAccess#require} first.
 * <p>
 * <b>Extension point for later</b> ({@code B4-02}): {@code PurchaseFacts} lives in this package and provides facts such
 * as {@code lastPurchaseAt}. {@code procurement} implements it, so this module never depends on {@code procurement}.
 * <p>
 * <b>May depend on:</b> {@code identity}, {@code supplier}, {@code delivery}, {@code reference}, {@code shared}. Not on
 * {@code catalog}: {@code catalog} depends on this module (D-35), and "is this supplier published" is answered by the
 * public {@code supplier.SupplierDirectory}.
 */
@ApplicationModule(displayName = "Relationships", allowedDependencies = {"identity", "supplier", "delivery", "reference", "shared"})
package kz.optibuy.relationships;

import org.springframework.modulith.ApplicationModule;
