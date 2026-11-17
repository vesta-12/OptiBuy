package kz.optibuy.identity;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.identity.persistence.Branch;
import kz.optibuy.identity.persistence.BranchRepository;
import kz.optibuy.identity.persistence.Organization;
import kz.optibuy.identity.persistence.OrganizationRepository;
import kz.optibuy.shared.api.ApiException;

/**
 * Read-only questions about a café for other modules. It does not check the access of a user: the caller
 * has called {@link OrganizationAccess#require} first.
 */
@Service
public class CafeBranches {

    private final OrganizationRepository organizations;
    private final BranchRepository branches;

    CafeBranches(OrganizationRepository organizations, BranchRepository branches) {
        this.organizations = organizations;
        this.branches = branches;
    }

    /**
     * Only a café has a catalog to read and branches to deliver to.
     *
     * @throws ApiException 404 {@code NOT_FOUND} for an organization that is not a café: the answer for an
     *         object that is not there
     */
    @Transactional(readOnly = true)
    public void requireCafe(UUID organizationId) {
        Organization organization = organizations.findById(organizationId)
                .orElseThrow(CafeBranches::notACafe);
        if (organization.getType() != OrganizationType.CAFE) {
            throw notACafe();
        }
    }

    /**
     * A branch of this organization, active or archived: an archived branch still has a delivery point, and a
     * purchase made earlier may refer to it.
     *
     * @throws ApiException 404 {@code NOT_FOUND} for a branch of another organization or one that does not exist
     */
    @Transactional(readOnly = true)
    public BranchRef requireBranch(UUID organizationId, UUID branchId) {
        Branch branch = branches.findByIdAndOrganizationId(branchId, organizationId)
                .orElseThrow(() -> ApiException.notFound("Branch not found").withMessage("NOT_FOUND.branch"));
        return ref(branch);
    }

    /**
     * The branches of this organization among the ids, by id (M-05: the names for a list of needs). An id that is not a
     * branch of the organization is not in the map.
     */
    @Transactional(readOnly = true)
    public Map<UUID, BranchRef> branches(UUID organizationId, Collection<UUID> branchIds) {
        Map<UUID, BranchRef> found = new HashMap<>();
        if (!branchIds.isEmpty()) {
            branches.findAllById(branchIds).stream().filter(branch -> branch.getOrganizationId().equals(organizationId))
                    .forEach(branch -> found.put(branch.getId(), ref(branch)));
        }
        return found;
    }

    /** M-09: the address of a branch of this organization, for the snapshot of a purchase. */
    @Transactional(readOnly = true)
    public BranchAddress addressOf(UUID organizationId, UUID branchId) {
        Branch branch = branches.findByIdAndOrganizationId(branchId, organizationId)
                .orElseThrow(() -> ApiException.notFound("Branch not found").withMessage("NOT_FOUND.branch"));
        return new BranchAddress(branch.getCity().name(), branch.getStreet(), branch.getBuilding(), branch.getUnit(),
                branch.getAddressComment(), branch.getLatitude(), branch.getLongitude());
    }

    /** M-09: the name of the café, for the text of a request. */
    @Transactional(readOnly = true)
    public String cafeName(UUID organizationId) {
        return organizations.findById(organizationId).map(Organization::getName).orElse("");
    }

    private static BranchRef ref(Branch branch) {
        return new BranchRef(branch.getId(), branch.getDeliveryZoneId(), branch.getName(), branch.isArchived());
    }

    private static ApiException notACafe() {
        return ApiException.notFound("Only a cafe has a catalog").withMessage("NOT_FOUND.catalog");
    }
}
