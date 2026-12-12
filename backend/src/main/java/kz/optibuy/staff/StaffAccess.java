package kz.optibuy.staff;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.shared.api.ApiException;
import kz.optibuy.staff.persistence.StaffMemberRepository;

/** The only way for a module to ask whether a user belongs to the platform staff, and to make one (D-42). */
@Service
public class StaffAccess {

    private final StaffMemberRepository staff;
    private final NamedParameterJdbcTemplate jdbc;
    private final StaffJournal journal;

    StaffAccess(StaffMemberRepository staff, NamedParameterJdbcTemplate jdbc, StaffJournal journal) {
        this.staff = staff;
        this.jdbc = jdbc;
        this.journal = journal;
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

    /** The ids of all staff members. The set is small (employees of the platform), so a caller may keep it for one request. */
    @Transactional(readOnly = true)
    public Set<UUID> staffUserIds() {
        return Set.copyOf(staff.findAllUserIds());
    }

    /** {@code true} if there is no staff member yet (the first administrator is made from the environment). */
    @Transactional(readOnly = true)
    public boolean isEmpty() {
        return staff.count() == 0;
    }

    /**
     * Makes the user an operator and writes {@code STAFF_ROLE_GRANTED}. The caller has already checked that its own actor is
     * allowed to do this ({@link #requireOperator}), or is the system itself ({@code actor == null}, the first administrator).
     * A user who already is staff is left as is and nothing is written.
     *
     * @param label what the journal shows as the name of the account (a display name)
     * @return {@code true} if the role was granted now
     */
    @Transactional
    public boolean grantOperator(UUID actor, UUID userId, String label) {
        int inserted = jdbc.update("""
                insert into staff_member (user_id, role, created_at) values (:user, 'OPERATOR', :now)
                on conflict (user_id) do nothing""", new MapSqlParameterSource("user", userId)
                .addValue("now", Instant.now().atOffset(ZoneOffset.UTC)));
        if (inserted == 0) {
            return false;
        }
        journal.record(actor, "STAFF_ROLE_GRANTED", "ACCOUNT", userId, label, Map.of("role", StaffRole.OPERATOR.name()));
        return true;
    }
}
