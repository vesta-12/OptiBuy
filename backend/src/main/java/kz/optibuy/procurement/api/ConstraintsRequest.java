package kz.optibuy.procurement.api;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import kz.optibuy.procurement.persistence.Cart.SupplierMode;
import kz.optibuy.procurement.service.CartInput.Constraints;

/** {@code CartConstraints & {version}}: the limits are replaced as a whole. */
public record ConstraintsRequest(
        LocalDate desiredDeliveryDate,
        @NotNull SupplierMode supplierMode,
        List<UUID> selectedSupplierIds,
        List<UUID> excludedSupplierIds,
        Integer maxSuppliers,
        @NotNull @PositiveOrZero Long version) {

    Constraints toService() {
        return new Constraints(desiredDeliveryDate, supplierMode, selectedSupplierIds, excludedSupplierIds, maxSuppliers);
    }
}
