package kz.optibuy.identity.service;

import java.util.Optional;
import java.util.UUID;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.identity.MembershipRole;
import kz.optibuy.identity.OrganizationCreatedByStaff;
import kz.optibuy.identity.OrganizationType;
import kz.optibuy.identity.persistence.Organization;
import kz.optibuy.identity.persistence.OrganizationMembership;
import kz.optibuy.identity.persistence.OrganizationMembershipRepository;
import kz.optibuy.identity.persistence.OrganizationRepository;
import kz.optibuy.identity.persistence.UserAccount;
import kz.optibuy.identity.persistence.UserAccountRepository;
import kz.optibuy.shared.api.ApiException;
import kz.optibuy.shared.api.FieldValidationException;
import kz.optibuy.staff.StaffAccess;

/**
 * User accounts: registration (closed by default, D-42), sign-in bookkeeping, the user's own profile and password, and the
 * accounts that staff makes. OPEN-01: the final registration and password-recovery method is not decided; the e-mail +
 * password variant is temporary.
 */
@Service
public class AccountService {

    public static final String EMAIL_TAKEN = "EMAIL_TAKEN";
    public static final String ACCOUNT_BLOCKED = "ACCOUNT_BLOCKED";

    private static final String EMAIL_UNIQUE_CONSTRAINT = "uq_user_account_email";

    /**
     * An account made by staff. {@code temporaryPassword} is the only moment it exists in clear text: it is for the response
     * that shows it once.
     */
    public record Provisioned(UserAccount user, Organization organization, String temporaryPassword) {

        @Override
        public String toString() {
            return "Provisioned[user=" + user.getId() + ", temporaryPassword=***]";
        }
    }

    private final UserAccountRepository users;
    private final OrganizationRepository organizations;
    private final OrganizationMembershipRepository memberships;
    private final PasswordEncoder passwordEncoder;
    private final TourService tours;
    private final SessionTerminator sessions;
    private final StaffAccess staff;
    private final ApplicationEventPublisher events;

    AccountService(UserAccountRepository users, OrganizationRepository organizations,
            OrganizationMembershipRepository memberships, PasswordEncoder passwordEncoder, TourService tours,
            SessionTerminator sessions, StaffAccess staff, ApplicationEventPublisher events) {
        this.tours = tours;
        this.users = users;
        this.organizations = organizations;
        this.memberships = memberships;
        this.passwordEncoder = passwordEncoder;
        this.sessions = sessions;
        this.staff = staff;
        this.events = events;
    }

    /**
     * @throws ApiException 409 {@link #EMAIL_TAKEN}; the unique constraint decides, so two parallel
     *         registrations of the same address cannot both succeed
     */
    @Transactional
    public UserAccount register(String email, String rawPassword, String displayName) {
        return create(email, passwordEncoder.encode(rawPassword), displayName, null, false);
    }

    /** The account as it is now. The session principal caches the name and the e-mail, so {@code /me} reads this. */
    @Transactional(readOnly = true)
    public UserAccount get(UUID userId) {
        return users.findById(userId).orElseThrow(ApiException::unauthenticated);
    }

    /**
     * Called after the password was verified, before the session is made.
     *
     * @throws ApiException 403 {@link #ACCOUNT_BLOCKED}
     */
    @Transactional
    public void signedIn(UUID userId) {
        UserAccount user = users.findById(userId).orElseThrow(ApiException::invalidCredentials);
        if (user.isBlocked()) {
            throw ApiException.of(HttpStatus.FORBIDDEN, ACCOUNT_BLOCKED, "The account is blocked");
        }
        users.touchLastLogin(userId);
    }

    /**
     * PATCH of the own profile. {@code null} leaves a field as it is; an empty phone clears it.
     *
     * @throws FieldValidationException on a blank name or a phone that is not a number of Kazakhstan
     */
    @Transactional
    public UserAccount updateProfile(UUID userId, String displayName, String phone) {
        UserAccount user = users.findByIdForUpdate(userId).orElseThrow(ApiException::unauthenticated);
        if (displayName != null) {
            if (displayName.isBlank()) {
                throw new FieldValidationException("displayName", "VALIDATION.required");
            }
            user.changeDisplayName(displayName);
        }
        if (phone != null) {
            user.changePhone(phone.isBlank() ? null : normalizedPhone(phone, "phone"));
        }
        return users.saveAndFlush(user);
    }

    /** Parses a phone or fails as a field error. */
    static String normalizedPhone(String phone, String field) {
        return PhoneNumbers.normalize(phone).orElseThrow(() -> new FieldValidationException(field, "VALIDATION.phoneKz"));
    }

    /**
     * Own password change: the other sessions of the user end, the current one stays.
     *
     * @throws FieldValidationException {@code currentPassword} is wrong
     */
    @Transactional
    public void changePassword(UUID userId, String currentPassword, String newPassword, String currentSessionId) {
        UserAccount user = users.findByIdForUpdate(userId).orElseThrow(ApiException::unauthenticated);
        if (!passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
            throw new FieldValidationException("currentPassword", "VALIDATION.currentPasswordWrong");
        }
        user.changePasswordHash(passwordEncoder.encode(newPassword), false);
        users.saveAndFlush(user);
        sessions.terminateAllExcept(userId, currentSessionId);
    }

    /**
     * An account that staff makes: the temporary password is generated, and the user must change it at the first sign-in.
     * With a type, also the organization of that type with the user as its OWNER, and {@link OrganizationCreatedByStaff} is
     * published inside this transaction.
     *
     * @param actor the staff member
     * @param type {@code null} for an account without an organization (a staff account)
     * @throws ApiException 409 {@link #EMAIL_TAKEN}
     */
    @Transactional
    public Provisioned provision(UUID actor, String email, String displayName, String phone, OrganizationType type,
            String organizationName) {
        String temporary = TemporaryPasswords.generate();
        UserAccount user = create(email, passwordEncoder.encode(temporary), displayName, phone, true);
        Organization organization = null;
        if (type != null) {
            organization = organizations.saveAndFlush(new Organization(organizationName, type));
            memberships.saveAndFlush(new OrganizationMembership(organization, user, MembershipRole.OWNER));
            events.publishEvent(new OrganizationCreatedByStaff(organization.getId(), type, organization.getName(), actor));
        }
        return new Provisioned(user, organization, temporary);
    }

    /**
     * The first administrator, from the environment. Does nothing if staff already exists. An existing user with this e-mail
     * becomes the operator and keeps the password; otherwise the user is made with the given password.
     *
     * @return {@code true} if an administrator was made
     */
    @Transactional
    public boolean bootstrapAdministrator(String email, String rawPassword) {
        if (!staff.isEmpty()) {
            return false;
        }
        String normalized = UserAccount.normalizeEmail(email);
        UserAccount user = users.findByEmail(normalized).orElse(null);
        if (user == null) {
            user = create(normalized, passwordEncoder.encode(rawPassword), "Administrator", null, false);
        }
        return staff.grantOperator(null, user.getId(), user.getDisplayName());
    }

    /** Looks an account up by e-mail. */
    @Transactional(readOnly = true)
    public Optional<UserAccount> findByEmail(String email) {
        return users.findByEmail(UserAccount.normalizeEmail(email));
    }

    private UserAccount create(String email, String passwordHash, String displayName, String phone, boolean temporary) {
        String normalizedEmail = UserAccount.normalizeEmail(email);
        if (users.existsByEmail(normalizedEmail)) {
            throw emailTaken();
        }
        UserAccount user = new UserAccount(normalizedEmail, passwordHash, displayName);
        if (phone != null) {
            user.changePhone(normalizedPhone(phone, "phone"));
        }
        if (temporary) {
            user.changePasswordHash(passwordHash, true);
        }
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

    public static ApiException emailTaken() {
        return ApiException.conflict(EMAIL_TAKEN, "An account with this e-mail already exists");
    }

    public static boolean violatesEmailUniqueness(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation
                    && EMAIL_UNIQUE_CONSTRAINT.equals(violation.getConstraintName())) {
                return true;
            }
        }
        return false;
    }
}
