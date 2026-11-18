package kz.optibuy.procurement.api;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

/** {@code {calculationId, variantId, cartVersion}}: the variant the user chose and the version of the need they saw. */
public record CheckoutRequest(@NotNull UUID calculationId, @NotNull UUID variantId, @NotNull @PositiveOrZero Long cartVersion) {
}
