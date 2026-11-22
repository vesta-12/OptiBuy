package kz.optibuy.procurement.api;

import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import kz.optibuy.procurement.service.Checkouts.SupplierDeliveryAddress;

/** {@code {supplierId, address}} (D-39): the address of the delivery of one supplier of the plan. */
public record SupplierDeliveryAddressRequest(@NotNull UUID supplierId, @NotNull @Valid DeliveryAddressRequest address) {

    SupplierDeliveryAddress toService() {
        return new SupplierDeliveryAddress(supplierId, address.toService());
    }
}
