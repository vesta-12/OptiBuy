/**
 * Identity: users, organizations, membership and permissions.
 * <p>
 * <b>Owns:</b> user accounts and credentials, organizations (café or supplier), membership of a
 * user in an organization with a role, and the mapping role -&gt; permissions.
 * <p>
 * <b>Public contract</b> (this package): {@link kz.optibuy.identity.AuthenticatedUser} (the session
 * principal), {@link kz.optibuy.identity.Permission}, {@link kz.optibuy.identity.MembershipRole},
 * {@link kz.optibuy.identity.OrganizationType} and {@link kz.optibuy.identity.OrganizationAccess}
 * &mdash; the only way for other modules to check access to an organization's data.
 * Sub-packages ({@code api}, {@code service}, {@code persistence}) are internal.
 * <p>
 * <b>May depend on:</b> {@code shared} only.
 */
@ApplicationModule(displayName = "Identity", allowedDependencies = "shared")
package kz.optibuy.identity;

import org.springframework.modulith.ApplicationModule;
