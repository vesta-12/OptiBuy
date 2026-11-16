package kz.optibuy.identity;

/**
 * Something a member may do inside one organization. Permissions are granted by the
 * {@link MembershipRole} and are always checked against a concrete organization with
 * {@link OrganizationAccess}; there are no global permissions.
 */
public enum Permission {
    ORGANIZATION_READ,
    ORGANIZATION_UPDATE,
    MEMBERS_READ,
    MEMBERS_MANAGE,
    BRANCHES_MANAGE,
    // M-02 catalog: reading the product catalog (every café role)
    CATALOG_READ
}
