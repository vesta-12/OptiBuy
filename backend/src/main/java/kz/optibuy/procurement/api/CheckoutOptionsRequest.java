package kz.optibuy.procurement.api;

import java.time.LocalDate;

import kz.optibuy.optimization.OptimizerInput;

/**
 * {@code CheckoutOptions} of the contract (D-35); every field may be left out and then is false / null. Boxed on purpose:
 * the API refuses a missing primitive, and {@code {}} is a valid body.
 */
public record CheckoutOptionsRequest(Boolean allowAlternatives, Boolean allowOverbuy, LocalDate desiredDeliveryDate) {

    public OptimizerInput.Options toOptions() {
        return new OptimizerInput.Options(Boolean.TRUE.equals(allowAlternatives), Boolean.TRUE.equals(allowOverbuy),
                desiredDeliveryDate);
    }
}
