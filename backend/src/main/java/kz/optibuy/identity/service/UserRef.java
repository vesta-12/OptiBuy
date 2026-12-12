package kz.optibuy.identity.service;

import java.util.UUID;

/** Who did something, as the admin panel shows it. */
public record UserRef(UUID id, String displayName) {
}
