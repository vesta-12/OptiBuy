package kz.optibuy.procurement.api;

import java.time.LocalDate;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import kz.optibuy.optimization.OptimizerResult;

/**
 * {@code {plan, options, fingerprint, desiredDeliveryDate}} (D-35): the plan the user chose, the conditions it was calculated
 * with (missing = all off), the fingerprint of the preview, the date.
 */
public record CheckoutRequest(@NotNull OptimizerResult.Kind plan, CheckoutOptionsRequest options, @NotBlank String fingerprint,
        LocalDate desiredDeliveryDate) {

    public CheckoutOptionsRequest optionsOrDefault() {
        return options == null ? new CheckoutOptionsRequest(false, false, null) : options;
    }
}
