package kz.optibuy.catalog.service;

import static kz.optibuy.identity.Permission.CATALOG_READ;

import java.util.UUID;

import org.springframework.stereotype.Component;

import kz.optibuy.identity.BranchRef;
import kz.optibuy.identity.CafeBranches;
import kz.optibuy.identity.OrganizationAccess;

/** The door of every catalog read of a café: the access check, "this is a café", and the café's own branch. */
@Component
class CatalogDoor {

    private final OrganizationAccess access;
    private final CafeBranches cafes;

    CatalogDoor(OrganizationAccess access, CafeBranches cafes) {
        this.access = access;
        this.cafes = cafes;
    }

    /**
     * @param branchId the branch to look from, or {@code null}
     * @return the branch, or {@code null} when none was asked about
     * @throws kz.optibuy.shared.api.ApiException 404 for an organization that is not the user's or not a café, and for a
     *         branch that is not the café's; 403 without the permission
     */
    BranchRef enter(UUID organizationId, UUID userId, UUID branchId) {
        access.require(organizationId, userId, CATALOG_READ);
        cafes.requireCafe(organizationId);
        return branchId == null ? null : cafes.requireBranch(organizationId, branchId);
    }
}
