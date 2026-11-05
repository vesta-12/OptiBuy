package kz.optibuy.identity.service;

import static kz.optibuy.identity.Permission.ORGANIZATION_READ;
import static kz.optibuy.identity.Permission.ORGANIZATION_UPDATE;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.identity.MembershipRole;
import kz.optibuy.identity.OrganizationAccess;
import kz.optibuy.identity.OrganizationType;
import kz.optibuy.identity.persistence.Organization;
import kz.optibuy.identity.persistence.OrganizationMembership;
import kz.optibuy.identity.persistence.OrganizationMembershipRepository;
import kz.optibuy.identity.persistence.OrganizationRepository;
import kz.optibuy.identity.persistence.UserAccountRepository;
import kz.optibuy.shared.api.ApiException;
import kz.optibuy.shared.api.PageRequests;
import kz.optibuy.shared.api.VersionCheck;

/**
 * Organizations as seen by one user. Every method returns the user's <em>membership</em>, which
 * carries the organization and the user's role in it; an organization is never returned to a user
 * who is not a member of it.
 */
@Service
public class OrganizationService {

    private static final Map<String, String> SORTABLE = Map.of(
            "name", "organization.name",
            "type", "organization.type",
            "createdAt", "organization.createdAt",
            "joinedAt", "createdAt");
    private static final Sort DEFAULT_SORT = Sort.by("organization.name");

    private final OrganizationRepository organizations;
    private final OrganizationMembershipRepository memberships;
    private final UserAccountRepository users;
    private final OrganizationAccess access;

    OrganizationService(OrganizationRepository organizations, OrganizationMembershipRepository memberships,
            UserAccountRepository users, OrganizationAccess access) {
        this.organizations = organizations;
        this.memberships = memberships;
        this.users = users;
        this.access = access;
    }

    /** Creates the organization and makes the creator its OWNER in one transaction. */
    @Transactional
    public OrganizationMembership create(UUID userId, String name, OrganizationType type) {
        Organization organization = organizations.saveAndFlush(new Organization(name, type));
        return memberships.saveAndFlush(
                new OrganizationMembership(organization, users.getReferenceById(userId), MembershipRole.OWNER));
    }

    @Transactional(readOnly = true)
    public Page<OrganizationMembership> listForUser(UUID userId, Pageable pageable) {
        return memberships.findByUser_Id(userId, PageRequests.restrictSort(pageable, SORTABLE, DEFAULT_SORT));
    }

    /** All organizations of the user, for the current-user endpoint. */
    @Transactional(readOnly = true)
    public List<OrganizationMembership> allForUser(UUID userId) {
        return memberships.findByUser_IdOrderByOrganization_NameAscIdAsc(userId);
    }

    @Transactional(readOnly = true)
    public OrganizationMembership get(UUID organizationId, UUID userId) {
        access.require(organizationId, userId, ORGANIZATION_READ);
        return ownMembership(organizationId, userId);
    }

    /** {@code clientVersion} is the version the user saw. Access comes first, so an outsider learns nothing from it. */
    @Transactional
    public OrganizationMembership rename(UUID organizationId, UUID userId, String name, long clientVersion) {
        access.require(organizationId, userId, ORGANIZATION_UPDATE);
        OrganizationMembership membership = ownMembership(organizationId, userId);
        VersionCheck.require(clientVersion, membership.getOrganization().getVersion());
        membership.getOrganization().rename(name);
        organizations.saveAndFlush(membership.getOrganization());
        return membership;
    }

    private OrganizationMembership ownMembership(UUID organizationId, UUID userId) {
        return memberships.findByOrganization_IdAndUser_Id(organizationId, userId)
                .orElseThrow(() -> ApiException.notFound("Organization not found").withMessage("NOT_FOUND.organization"));
    }
}
