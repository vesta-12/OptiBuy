package kz.optibuy.identity.persistence;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface UserAccountRepository extends JpaRepository<UserAccount, UUID> {

    /** The argument must already be normalized, see {@link UserAccount#normalizeEmail}. */
    Optional<UserAccount> findByEmail(String email);

    boolean existsByEmail(String email);
}
