package kz.optibuy.procurement.api;

import java.math.BigDecimal;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import kz.optibuy.procurement.service.Checkouts.DeliveryAddress;

/**
 * The address of a delivery chosen at the checkout (D-39): the type {@code Address} of the contract, with the limits of the address
 * of a branch. The city is judged by the service ({@code ALMATY} only), the point is both coordinates or none.
 */
public record DeliveryAddressRequest(
        @NotBlank String city,
        @NotBlank @Size(max = 200) String street,
        @NotBlank @Size(max = 50) String building,
        @Size(max = 50) String unit,
        @Size(max = 500) String comment,
        @Valid LocationRequest location) {

    public record LocationRequest(@NotNull BigDecimal lat, @NotNull BigDecimal lng) {
    }

    DeliveryAddress toService() {
        return new DeliveryAddress(city, street, building, unit, comment, location == null ? null : location.lat(),
                location == null ? null : location.lng());
    }
}
