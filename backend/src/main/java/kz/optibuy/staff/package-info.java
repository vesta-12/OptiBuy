/**
 * Staff: service roles of the platform's own employees (operators).
 * <p>
 * <b>Owns:</b> who is a member of the OptiBuy staff and with which service role. A staff role is not a
 * membership in an organization and gives no access to organization data by itself. Also the journal of
 * service actions and the platform settings ({@code D-42}). The first operator comes from the environment
 * ({@code ADMIN_EMAIL}, {@code ADMIN_PASSWORD}), the next ones are made in the admin panel.
 * <p>
 * <b>Public contract</b> (this package): {@link kz.optibuy.staff.StaffRole},
 * {@link kz.optibuy.staff.StaffAccess}, {@link kz.optibuy.staff.StaffJournal} and {@link kz.optibuy.staff.PlatformSettings}. Sub-package {@code persistence} is internal. The module has no
 * link to {@code identity}: a staff member is a bare user id.
 * <p>
 * <b>May depend on:</b> {@code shared} only. {@code reference}, {@code identity}, {@code catalog} and
 * {@code supplier} may depend on it.
 */
@ApplicationModule(displayName = "Staff", allowedDependencies = {"shared"})
package kz.optibuy.staff;

import org.springframework.modulith.ApplicationModule;
