/**
 * Relationships: the "My suppliers" list of a café.
 * <p>
 * <b>Owns:</b> a café's suppliers, private contacts and café-specific terms, and the history of
 * cooperation with them ({@code D-15}).
 * <p>
 * <b>Extension point for later</b> ({@code B4-02}): {@code PurchaseFacts} lives in this package and
 * provides facts such as {@code lastPurchaseAt}. {@code procurement} implements it, so this module never
 * depends on {@code procurement}.
 * <p>
 * <b>May depend on:</b> {@code identity}, {@code supplier}, {@code catalog}, {@code delivery},
 * {@code reference}, {@code shared}.
 * <p>
 * Not implemented yet. The detailed contract is in {@code docs/architecture/backend.md}.
 */
@ApplicationModule(displayName = "Relationships", allowedDependencies = {"identity", "supplier", "catalog", "delivery", "reference", "shared"})
package kz.optibuy.relationships;

import org.springframework.modulith.ApplicationModule;
