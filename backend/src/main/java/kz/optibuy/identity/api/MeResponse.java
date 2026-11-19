package kz.optibuy.identity.api;

import java.util.List;
import java.util.UUID;

import kz.optibuy.identity.AuthenticatedUser;
import kz.optibuy.identity.persistence.OrganizationMembership;
import kz.optibuy.staff.StaffRole;

public record MeResponse(UUID id, String email, String displayName, List<MembershipSummary> memberships,
        StaffRole staffRole, TourStateDto tour) {

    static MeResponse of(AuthenticatedUser user, List<OrganizationMembership> memberships, StaffRole staffRole,
            TourStateDto tour) {
        return new MeResponse(user.id(), user.email(), user.displayName(),
                memberships.stream().map(MembershipSummary::from).toList(), staffRole, tour);
    }
}
