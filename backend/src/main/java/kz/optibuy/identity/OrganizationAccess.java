package kz.optibuy.identity;

import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.identity.persistence.OrganizationMembershipRepository;
import kz.optibuy.shared.api.ApiException;

/**
 * The only way for a module to decide whether a user may touch the data of an organization.
 * <p>
 * An {@code organizationId} that comes from a request is never proof of access. Every
 * organization-scoped operation calls {@link #require} first, and every nested resource must be
 * looked up by its own id <em>and</em> the organization id, otherwise a user could reach a foreign
 * object by guessing its id (IDOR).
 */
@Service
public class OrganizationAccess {

    static final String ORGANIZATION_NOT_FOUND = "Organization not found";

    private final OrganizationMembershipRepository memberships;

    OrganizationAccess(OrganizationMembershipRepository memberships) {
        this.memberships = memberships;
    }

    /**
     * Checks that the user is a member of the organization and that the role grants the permission.
     *
     * @return the role of the user in the organization
     * @throws ApiException 404 {@code NOT_FOUND} if the user is not a member (the same answer as for
     *         an organization that does not exist, so foreign organizations are not revealed);
     *         403 {@code ACCESS_DENIED} if the user is a member without the permission
     */
    @Transactional(readOnly = true)
    public MembershipRole require(UUID organizationId, UUID userId, Permission permission) {
        MembershipRole role = memberships.findRole(organizationId, userId)
                .orElseThrow(() -> ApiException.notFound(ORGANIZATION_NOT_FOUND).withMessage("NOT_FOUND.organization"));
        if (!role.grants(permission)) {
            throw ApiException.accessDenied();
        }
        return role;
    }
}
