package kz.optibuy.identity;

import java.util.UUID;

/**
 * A branch of a café as other modules see it: its id, the delivery zone it is in ({@code null} if not set), its name
 * and whether it is archived (M-05: an archived branch cannot be chosen for a new need).
 */
public record BranchRef(UUID id, UUID deliveryZoneId, String name, boolean archived) {
}
