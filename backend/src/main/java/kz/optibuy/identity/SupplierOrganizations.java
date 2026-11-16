package kz.optibuy.identity;

import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.identity.persistence.Organization;
import kz.optibuy.identity.persistence.OrganizationRepository;
import kz.optibuy.shared.api.ApiException;

/**
 * Read-only questions about a supplier organization for other modules (M-03). It does not check the access of a
 * user: the caller has called {@link OrganizationAccess#require} first.
 */
@Service
public class SupplierOrganizations {

    private final OrganizationRepository organizations;

    SupplierOrganizations(OrganizationRepository organizations) {
        this.organizations = organizations;
    }

    /**
     * Only a supplier has a supplier cabinet.
     *
     * @return the name of the organization
     * @throws ApiException 404 {@code NOT_FOUND} for an organization that is not a supplier: the answer for an
     *         object that is not there
     */
    @Transactional(readOnly = true)
    public String requireSupplier(UUID organizationId) {
        Organization organization = organizations.findById(organizationId)
                .orElseThrow(SupplierOrganizations::notASupplier);
        if (organization.getType() != OrganizationType.SUPPLIER) {
            throw notASupplier();
        }
        return organization.getName();
    }

    private static ApiException notASupplier() {
        return ApiException.notFound("Only a supplier has a supplier cabinet").withMessage("NOT_FOUND.supplierCabinet");
    }
}
