package kz.optibuy.identity.api;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import kz.optibuy.identity.MembershipRole;
import kz.optibuy.identity.OrganizationType;
import kz.optibuy.identity.Permission;
import kz.optibuy.identity.persistence.OrganizationMembership;

/**
 * One organization of the current user, as listed in {@link MeResponse}. {@code permissions} are computed from the role
 * and limited to the side of the marketplace the organization is on (a café owner does not get the supplier cabinet's
 * permissions, which its routes refuse anyway), so the frontend can show actions by them.
 */
public record MembershipSummary(UUID membershipId, UUID organizationId, String organizationName,
        OrganizationType organizationType, MembershipRole role, List<Permission> permissions) {

    private static final Set<Permission> SUPPLIER_ONLY = EnumSet.of(Permission.PROFILE_MANAGE, Permission.SUPPLIER_DATA_READ,
            Permission.CATALOG_MANAGE, Permission.DELIVERY_MANAGE);
    private static final Set<Permission> CAFE_ONLY = EnumSet.of(Permission.BRANCHES_MANAGE, Permission.CATALOG_READ,
            Permission.PURCHASES_READ, Permission.PURCHASES_EDIT);

    static MembershipSummary from(OrganizationMembership membership) {
        OrganizationType type = membership.getOrganization().getType();
        Set<Permission> excluded = type == OrganizationType.CAFE ? SUPPLIER_ONLY : CAFE_ONLY;
        List<Permission> permissions = membership.getRole().permissions().stream()
                .filter(permission -> !excluded.contains(permission)).toList();
        return new MembershipSummary(membership.getId(), membership.getOrganization().getId(),
                membership.getOrganization().getName(), type, membership.getRole(), permissions);
    }
}
