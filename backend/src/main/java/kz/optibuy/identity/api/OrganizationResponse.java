package kz.optibuy.identity.api;

import java.time.Instant;
import java.util.UUID;

import kz.optibuy.identity.MembershipRole;
import kz.optibuy.identity.OrganizationType;
import kz.optibuy.identity.persistence.Organization;
import kz.optibuy.identity.persistence.OrganizationMembership;

/** An organization together with the role the current user has in it. */
public record OrganizationResponse(UUID id, String name, OrganizationType type, MembershipRole myRole,
        Instant createdAt, Instant updatedAt, long version) {

    static OrganizationResponse from(OrganizationMembership membership) {
        Organization organization = membership.getOrganization();
        return new OrganizationResponse(organization.getId(), organization.getName(), organization.getType(),
                membership.getRole(), organization.getCreatedAt(), organization.getUpdatedAt(), organization.getVersion());
    }
}
