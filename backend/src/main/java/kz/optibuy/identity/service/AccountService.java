package kz.optibuy.identity.service;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.identity.persistence.UserAccount;
import kz.optibuy.identity.persistence.UserAccountRepository;
import kz.optibuy.shared.api.ApiException;

/**
 * Registration of user accounts. OPEN-01: the final registration and password-recovery method is
 * not decided; this is the minimal e-mail + password variant and it is temporary.
 */
@Service
public class AccountService {

    public static final String EMAIL_TAKEN = "EMAIL_TAKEN";

    private static final String EMAIL_UNIQUE_CONSTRAINT = "uq_user_account_email";

    private final UserAccountRepository users;
    private final PasswordEncoder passwordEncoder;
    private final TourService tours;

    AccountService(UserAccountRepository users, PasswordEncoder passwordEncoder, TourService tours) {
        this.tours = tours;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
    }

    /**
     * @throws ApiException 409 {@link #EMAIL_TAKEN}; the unique constraint decides, so two parallel
     *         registrations of the same address cannot both succeed
     */
    @Transactional
    public UserAccount register(String email, String rawPassword, String displayName) {
        String normalizedEmail = UserAccount.normalizeEmail(email);
        if (users.existsByEmail(normalizedEmail)) {
            throw emailTaken();
        }
        UserAccount user = new UserAccount(normalizedEmail, passwordEncoder.encode(rawPassword), displayName);
        try {
            UserAccount saved = users.saveAndFlush(user);
            tours.startFor(saved.getId()); // D-31: a new user gets the tour, in the same transaction
            return saved;
        } catch (DataIntegrityViolationException e) {
            if (violatesEmailUniqueness(e)) {
                throw emailTaken();
            }
            throw e;
        }
    }

    private static ApiException emailTaken() {
        return ApiException.conflict(EMAIL_TAKEN, "An account with this e-mail already exists");
    }

    private static boolean violatesEmailUniqueness(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation
                    && EMAIL_UNIQUE_CONSTRAINT.equals(violation.getConstraintName())) {
                return true;
            }
        }
        return false;
    }
}
