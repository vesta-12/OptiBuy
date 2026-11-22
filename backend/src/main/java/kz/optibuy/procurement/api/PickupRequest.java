package kz.optibuy.procurement.api;

import jakarta.validation.constraints.NotNull;

/** {@code {pickup}} (D-38): the café picks the order of the supplier up itself, or does not. */
public record PickupRequest(@NotNull Boolean pickup) {
}
