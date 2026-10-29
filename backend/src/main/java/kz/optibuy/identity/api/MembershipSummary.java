package kz.optibuy.identity.api;

import java.util.UUID;

import kz.optibuy.identity.MembershipRole;
import kz.optibuy.identity.OrganizationType;
import kz.optibuy.identity.persistence.OrganizationMembership;

/** One organization of the current user, as listed in {@link MeResponse}. */
public record MembershipSummary(UUID organizationId, String organizationName, OrganizationType organizationType,
        MembershipRole role) {

    static MembershipSummary from(OrganizationMembership membership) {
        return new MembershipSummary(membership.getOrganization().getId(), membership.getOrganization().getName(),
                membership.getOrganization().getType(), membership.getRole());
    }
}
