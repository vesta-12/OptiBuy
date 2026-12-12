package kz.optibuy.identity.persistence;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserAccountRepository extends JpaRepository<UserAccount, UUID> {

    /** The argument must already be normalized, see {@link UserAccount#normalizeEmail}. */
    Optional<UserAccount> findByEmail(String email);

    boolean existsByEmail(String email);

    /** A plain update: {@code version} and {@code updatedAt} stay as they are (a sign-in is not an edit of the account). */
    @Modifying
    @Query(value = "update user_account set last_login_at = now() where id = :id", nativeQuery = true)
    void touchLastLogin(@Param("id") UUID id);

    /** Takes a row lock, so changes of one account (block, password, e-mail) follow one after another. */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from UserAccount u where u.id = :id")
    Optional<UserAccount> findByIdForUpdate(@Param("id") UUID id);
}
