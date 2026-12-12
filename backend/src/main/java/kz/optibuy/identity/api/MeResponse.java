package kz.optibuy.identity.api;

import java.util.List;
import java.util.UUID;

import kz.optibuy.identity.persistence.OrganizationMembership;
import kz.optibuy.identity.persistence.UserAccount;
import kz.optibuy.staff.StaffRole;

/** The current user. Read from the database, not from the session principal, which caches the name and the e-mail. */
public record MeResponse(UUID id, String email, String displayName, String phone, boolean mustChangePassword,
        List<MembershipSummary> memberships, StaffRole staffRole, TourStateDto tour) {

    static MeResponse of(UserAccount account, List<OrganizationMembership> memberships, StaffRole staffRole, TourStateDto tour) {
        return new MeResponse(account.getId(), account.getEmail(), account.getDisplayName(), account.getPhone(),
                account.isMustChangePassword(), memberships.stream().map(MembershipSummary::from).toList(), staffRole, tour);
    }
}
