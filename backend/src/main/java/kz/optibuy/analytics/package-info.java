/**
 * Analytics: statistics of a supplier, the year of a cafe, pseudonymous product analytics and the rating of the app
 * ({@code D-40}, {@code docs/api/11-analytics.md}).
 * <p>
 * <b>Owns:</b> the daily facts of what a cafe looked at and put into the cart (one row per cafe, supplier, object and day;
 * the supplier gets only counts and never a name of a cafe, and a count of cafes below three is hidden), the active time of
 * the users of a cafe by screen, the pseudonyms ({@code analytics_subject}, the key is an HMAC of the user id under
 * {@code ANALYTICS_SUBJECT_SECRET}), the events of the product and the ratings, which hold the pseudonym and nothing that names a
 * user, an organization, an address or a device.
 * <p>
 * <b>Exposes:</b> nothing: the module has a REST API only, and nothing depends on it. It <em>listens</em> to the events that
 * {@code catalog} ({@code SupplierProfileViewed}, {@code OffersShown}) and {@code procurement} ({@code CartLineAdded}) publish
 * from their base packages, writes after the commit in a transaction of its own and never lets a failure reach the reader or the
 * cart. The numbers about orders come from {@code procurement.PurchaseStatistics}.
 * <p>
 * <b>May depend on:</b> {@code identity}, {@code supplier}, {@code catalog}, {@code procurement}, {@code reference}, {@code shared}.
 * It is the top of the module graph.
 */
@ApplicationModule(displayName = "Analytics", allowedDependencies = {"identity", "supplier", "catalog", "procurement", "reference", "shared"})
package kz.optibuy.analytics;

import org.springframework.modulith.ApplicationModule;
