/**
 * Identity: users, organizations, membership and permissions.
 * <p>
 * <b>Owns:</b> user accounts and credentials, sessions, organizations (café or supplier), branches of a
 * café, membership of a user in an organization with a role, the mapping role -&gt; permissions,
 * invitations and staff access. Branches, invitations and staff access are not implemented yet.
 * An organization is not a physical location: a café has several branches ({@code D-13}).
 * <p>
 * <b>Public contract</b> (this package): {@link kz.optibuy.identity.AuthenticatedUser} (the session
 * principal), {@link kz.optibuy.identity.Permission}, {@link kz.optibuy.identity.MembershipRole},
 * {@link kz.optibuy.identity.OrganizationType} and {@link kz.optibuy.identity.OrganizationAccess}
 * &mdash; the only way for other modules to check access to an organization's data.
 * Sub-packages ({@code api}, {@code service}, {@code persistence}) are internal.
 * <p>
 * <b>May depend on:</b> {@code reference} (the delivery zone of a branch), {@code staff} (the service role in {@code Me}),
 * {@code shared}.
 */
@ApplicationModule(displayName = "Identity", allowedDependencies = {"reference", "staff", "shared"})
package kz.optibuy.identity;

import org.springframework.modulith.ApplicationModule;
