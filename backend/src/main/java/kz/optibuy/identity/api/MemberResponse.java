package kz.optibuy.identity.api;

import java.time.Instant;
import java.util.UUID;

import kz.optibuy.identity.MembershipRole;
import kz.optibuy.identity.persistence.OrganizationMembership;

public record MemberResponse(UUID membershipId, UUID userId, String email, String displayName, MembershipRole role,
        Instant joinedAt) {

    static MemberResponse from(OrganizationMembership membership) {
        return new MemberResponse(membership.getId(), membership.getUser().getId(), membership.getUser().getEmail(),
                membership.getUser().getDisplayName(), membership.getRole(), membership.getCreatedAt());
    }
}
