package kz.optibuy.identity.service;

import static kz.optibuy.identity.Permission.MEMBERS_MANAGE;
import static kz.optibuy.identity.Permission.MEMBERS_READ;

import java.util.Map;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.identity.MembershipRole;
import kz.optibuy.identity.OrganizationAccess;
import kz.optibuy.identity.persistence.Organization;
import kz.optibuy.identity.persistence.OrganizationMembership;
import kz.optibuy.identity.persistence.OrganizationMembershipRepository;
import kz.optibuy.identity.persistence.OrganizationRepository;
import kz.optibuy.identity.persistence.UserAccount;
import kz.optibuy.identity.persistence.UserAccountRepository;
import kz.optibuy.shared.api.ApiException;
import kz.optibuy.shared.api.PageRequests;

/**
 * Members of one organization. The first step of every method is the access check; a membership is
 * always looked up by its id <em>and</em> the organization id from the same request path.
 * Invitations of not yet registered people are an open decision, so a member can only be added if
 * the account already exists.
 */
@Service
public class MembershipService {

    public static final String ALREADY_MEMBER = "ALREADY_MEMBER";
    public static final String LAST_OWNER = "LAST_OWNER";

    private static final Map<String, String> SORTABLE = Map.of(
            "email", "user.email",
            "displayName", "user.displayName",
            "role", "role",
            "joinedAt", "createdAt");
    private static final Sort DEFAULT_SORT = Sort.by("createdAt");

    private final OrganizationRepository organizations;
    private final OrganizationMembershipRepository memberships;
    private final UserAccountRepository users;
    private final OrganizationAccess access;

    MembershipService(OrganizationRepository organizations, OrganizationMembershipRepository memberships,
            UserAccountRepository users, OrganizationAccess access) {
        this.organizations = organizations;
        this.memberships = memberships;
        this.users = users;
        this.access = access;
    }

    @Transactional(readOnly = true)
    public Page<OrganizationMembership> list(UUID organizationId, UUID actorId, Pageable pageable) {
        access.require(organizationId, actorId, MEMBERS_READ);
        return memberships.findByOrganization_Id(organizationId,
                PageRequests.restrictSort(pageable, SORTABLE, DEFAULT_SORT));
    }

    /**
     * @throws ApiException 404 if no account has this e-mail; 409 {@link #ALREADY_MEMBER}
     */
    @Transactional
    public OrganizationMembership add(UUID organizationId, UUID actorId, String email, MembershipRole role) {
        access.require(organizationId, actorId, MEMBERS_MANAGE);
        Organization organization = lockOrganization(organizationId);
        UserAccount user = users.findByEmail(UserAccount.normalizeEmail(email))
                .orElseThrow(() -> ApiException.notFound("No registered user with this e-mail").withMessage("NOT_FOUND.user"));
        if (memberships.existsByOrganization_IdAndUser_Id(organizationId, user.getId())) {
            throw ApiException.conflict(ALREADY_MEMBER, "The user is already a member of this organization");
        }
        return memberships.saveAndFlush(new OrganizationMembership(organization, user, role));
    }

    /**
     * @throws ApiException 404 if the membership does not exist <em>in this organization</em>;
     *         409 {@link #LAST_OWNER} if it is the only OWNER
     */
    @Transactional
    public void remove(UUID organizationId, UUID actorId, UUID membershipId) {
        access.require(organizationId, actorId, MEMBERS_MANAGE);
        lockOrganization(organizationId);
        OrganizationMembership target = memberships.findByIdAndOrganization_Id(membershipId, organizationId)
                .orElseThrow(() -> ApiException.notFound("Membership not found").withMessage("NOT_FOUND.membership"));
        if (target.getRole() == MembershipRole.OWNER
                && memberships.countByOrganization_IdAndRole(organizationId, MembershipRole.OWNER) <= 1) {
            throw ApiException.conflict(LAST_OWNER, "The last owner of an organization cannot be removed");
        }
        memberships.delete(target);
    }

    /** Serializes membership changes of one organization (see the repository method). */
    private Organization lockOrganization(UUID organizationId) {
        return organizations.findByIdForUpdate(organizationId)
                .orElseThrow(() -> ApiException.notFound("Organization not found").withMessage("NOT_FOUND.organization"));
    }
}
