package kz.optibuy.staff;

import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.shared.api.ApiException;
import kz.optibuy.staff.persistence.StaffMemberRepository;

/** The only way for a module to ask whether a user belongs to the platform staff. */
@Service
public class StaffAccess {

    private final StaffMemberRepository staff;

    StaffAccess(StaffMemberRepository staff) {
        this.staff = staff;
    }

    /** The service role of the user, or empty if the user is not staff. */
    @Transactional(readOnly = true)
    public Optional<StaffRole> roleOf(UUID userId) {
        return staff.findRole(userId);
    }

    /**
     * Checks that the user is an operator.
     *
     * @return the role of the user
     * @throws ApiException 404 {@code NOT_FOUND} if the user is not staff (the same answer as for a
     *         resource that does not exist, so the staff area is not revealed)
     */
    @Transactional(readOnly = true)
    public StaffRole requireOperator(UUID userId) {
        return roleOf(userId).filter(role -> role == StaffRole.OPERATOR)
                .orElseThrow(() -> ApiException.notFound("Not found"));
    }
}
