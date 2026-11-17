package kz.optibuy.procurement.api;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

/** {@code {cartVersion}}: the version of the need the client saw; a stale one is {@code 409 CONCURRENT_MODIFICATION}. */
public record CalculateRequest(@NotNull @PositiveOrZero Long cartVersion) {
}
