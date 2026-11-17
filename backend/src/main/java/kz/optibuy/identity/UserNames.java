package kz.optibuy.identity;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.identity.persistence.UserAccountRepository;

/**
 * Display names of users for other modules (M-04: who uploaded a price list). Nothing else about a user is exposed.
 * It does not check access: the caller has decided that the reader may see who did something.
 */
@Service
public class UserNames {

    private final UserAccountRepository users;

    UserNames(UserAccountRepository users) {
        this.users = users;
    }

    /** The users that exist, by id. An id without a user is not in the map. */
    @Transactional(readOnly = true)
    public Map<UUID, String> displayNames(Collection<UUID> userIds) {
        Map<UUID, String> names = new HashMap<>();
        if (!userIds.isEmpty()) {
            users.findAllById(userIds).forEach(user -> names.put(user.getId(), user.getDisplayName()));
        }
        return names;
    }
}
