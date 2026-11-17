package kz.optibuy.identity;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.identity.persistence.UserAccountRepository;

/**
 * Read-only names of users for other modules (M-05: the author of a need, {@code UserRef}). It does not check the
 * access of a user: the caller has called {@link OrganizationAccess#require} first and asks only about users it
 * already holds an id of.
 */
@Service
public class UserDirectory {

    private final UserAccountRepository users;

    UserDirectory(UserAccountRepository users) {
        this.users = users;
    }

    /** The display names of the users that exist, by id. An id without an account is not in the map. */
    @Transactional(readOnly = true)
    public Map<UUID, String> displayNames(Collection<UUID> userIds) {
        Map<UUID, String> names = new HashMap<>();
        if (!userIds.isEmpty()) {
            users.findAllById(userIds).forEach(user -> names.put(user.getId(), user.getDisplayName()));
        }
        return names;
    }
}
