package kz.optibuy.procurement.api;

import java.time.LocalDate;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import kz.optibuy.optimization.OptimizerResult;
import kz.optibuy.procurement.service.Checkouts.DeliveryAddress;
import kz.optibuy.procurement.service.Checkouts.SupplierDeliveryAddress;

/**
 * {@code {plan, options, fingerprint, desiredDeliveryDate, deliveryAddress?, supplierDeliveryAddresses?}} (D-35, D-39): the plan the
 * user chose, the conditions it was calculated with (missing = all off), the fingerprint of the preview, the date, and the
 * addresses of delivery chosen at the checkout: one for every supplier, and one for single suppliers (they win). Missing: the
 * address of the branch. The addresses are not in the fingerprint: they do not change the calculation.
 */
public record CheckoutRequest(@NotNull OptimizerResult.Kind plan, CheckoutOptionsRequest options, @NotBlank String fingerprint,
        LocalDate desiredDeliveryDate, @Valid DeliveryAddressRequest deliveryAddress,
        @Size(max = 100) List<@NotNull @Valid SupplierDeliveryAddressRequest> supplierDeliveryAddresses) {

    public CheckoutOptionsRequest optionsOrDefault() {
        return options == null ? new CheckoutOptionsRequest(false, false, null) : options;
    }

    DeliveryAddress commonAddress() {
        return deliveryAddress == null ? null : deliveryAddress.toService();
    }

    List<SupplierDeliveryAddress> supplierAddresses() {
        return supplierDeliveryAddresses == null ? List.of()
                : supplierDeliveryAddresses.stream().map(SupplierDeliveryAddressRequest::toService).toList();
    }
}
