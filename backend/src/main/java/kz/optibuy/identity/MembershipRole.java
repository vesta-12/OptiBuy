package kz.optibuy.identity;

import static kz.optibuy.identity.Permission.BRANCHES_MANAGE;
import static kz.optibuy.identity.Permission.CATALOG_READ;
import static kz.optibuy.identity.Permission.MEMBERS_MANAGE;
import static kz.optibuy.identity.Permission.MEMBERS_READ;
import static kz.optibuy.identity.Permission.ORGANIZATION_READ;
import static kz.optibuy.identity.Permission.ORGANIZATION_UPDATE;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/** The role of a user in one organization and the permissions it grants. */
public enum MembershipRole {

    OWNER(EnumSet.of(ORGANIZATION_READ, ORGANIZATION_UPDATE, MEMBERS_READ, MEMBERS_MANAGE, BRANCHES_MANAGE,
            CATALOG_READ)), // M-02 catalog
    MEMBER(EnumSet.of(ORGANIZATION_READ, MEMBERS_READ, CATALOG_READ)); // M-02 catalog

    private final Set<Permission> permissions;

    MembershipRole(Set<Permission> permissions) {
        this.permissions = Collections.unmodifiableSet(permissions);
    }

    public Set<Permission> permissions() {
        return permissions;
    }

    public boolean grants(Permission permission) {
        return permissions.contains(permission);
    }
}
