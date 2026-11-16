package kz.optibuy.identity;

import java.util.UUID;

/** A branch of a café as other modules see it: its id and the delivery zone it is in ({@code null} if not set). */
public record BranchRef(UUID id, UUID deliveryZoneId) {
}
