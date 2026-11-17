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
    CATALOG_READ,
    // M-03 supplier cabinet: the profile, the offers and the delivery terms of a supplier. The organization type
    // is checked by the endpoint itself: a café owner has these permissions too, and gets 404 on a supplier route.
    PROFILE_MANAGE,
    SUPPLIER_DATA_READ,
    CATALOG_MANAGE,
    DELIVERY_MANAGE,
    // M-05 procurement: the needs (carts) of a café. An analyst (MEMBER) reads, the owner edits.
    PURCHASES_READ,
    PURCHASES_EDIT
}
