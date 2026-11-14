package kz.optibuy.identity;

import java.io.Serial;
import java.io.Serializable;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import org.springframework.security.core.CredentialsContainer;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import kz.optibuy.shared.logging.UserLogFilter;

/**
 * The authenticated principal stored in the HTTP session. Controllers of any module read it with
 * {@code @AuthenticationPrincipal AuthenticatedUser user} and use {@link #id()} for access checks
 * ({@link OrganizationAccess}); the principal itself carries no organization permissions.
 * <p>
 * It never keeps the password hash after authentication: the hash is {@code transient} (never
 * serialized into the session store) and is erased by {@link #eraseCredentials()}.
 * <p>
 * {@link #getUsername()} returns the user id, not the e-mail: it becomes the session's principal
 * name (indexed column of 100 characters) and stays stable if the e-mail ever changes.
 */
public final class AuthenticatedUser implements UserDetails, CredentialsContainer, Serializable, UserLogFilter.UserIdentity {

    @Serial
    private static final long serialVersionUID = 1L;

    private final UUID id;
    private final String email;
    private final String displayName;
    private transient String passwordHash;

    private AuthenticatedUser(UUID id, String email, String displayName, String passwordHash) {
        this.id = Objects.requireNonNull(id, "id");
        this.email = Objects.requireNonNull(email, "email");
        this.displayName = Objects.requireNonNull(displayName, "displayName");
        this.passwordHash = passwordHash;
    }

    /** A principal without credentials. */
    public static AuthenticatedUser of(UUID id, String email, String displayName) {
        return new AuthenticatedUser(id, email, displayName, null);
    }

    /** A principal as loaded for password verification; it is cleaned by Spring Security afterwards. */
    public static AuthenticatedUser forPasswordCheck(UUID id, String email, String displayName, String passwordHash) {
        return new AuthenticatedUser(id, email, displayName, Objects.requireNonNull(passwordHash, "passwordHash"));
    }

    public UUID id() {
        return id;
    }

    public String email() {
        return email;
    }

    public String displayName() {
        return displayName;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of();
    }

    @Override
    public String getPassword() {
        return passwordHash;
    }

    /** The user id as text (see the class comment). */
    @Override
    public String getUsername() {
        return id.toString();
    }

    @Override
    public void eraseCredentials() {
        this.passwordHash = null;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof AuthenticatedUser that && id.equals(that.id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    @Override
    public String toString() {
        return "AuthenticatedUser[id=" + id + "]";
    }
}
