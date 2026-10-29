package kz.optibuy.identity.api;

import java.util.UUID;

import kz.optibuy.identity.persistence.UserAccount;

public record UserResponse(UUID id, String email, String displayName) {

    static UserResponse from(UserAccount user) {
        return new UserResponse(user.getId(), user.getEmail(), user.getDisplayName());
    }
}
