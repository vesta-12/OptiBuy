package kz.optibuy.procurement.api;

import java.time.LocalDate;

import kz.optibuy.optimization.OptimizerInput;

/** {@code CheckoutOptions} of the contract (D-35); every field defaults to false / null. */
public record CheckoutOptionsRequest(boolean allowAlternatives, boolean allowOverbuy, LocalDate desiredDeliveryDate) {

    public OptimizerInput.Options toOptions() {
        return new OptimizerInput.Options(allowAlternatives, allowOverbuy, desiredDeliveryDate);
    }
}
