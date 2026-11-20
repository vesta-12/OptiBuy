package kz.optibuy.procurement.api;

import java.time.LocalDate;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import kz.optibuy.optimization.PlannerResult;

/** {@code {plan, fingerprint, desiredDeliveryDate}}: the plan the user chose, the fingerprint of the preview, the date. */
public record CheckoutRequest(@NotNull PlannerResult.Kind plan, @NotBlank String fingerprint, LocalDate desiredDeliveryDate) {
}
