package kz.optibuy.catalog.service;

import java.math.BigDecimal;
import java.util.Locale;

import kz.optibuy.supplier.SupplierAddress;

/**
 * {@code SupplierAddressView} of {@code docs/api/03-catalog.md} (D-37): the address of a supplier for a café. The line is built
 * here, in the language of the request; {@code location} is {@code null} when the address was not found on the map.
 */
public record SupplierAddressView(String line, String comment, Location location) {

    public record Location(BigDecimal lat, BigDecimal lng) {
    }

    /** {@code null} for a supplier that gave no address. */
    static SupplierAddressView of(SupplierAddress address, Locale language) {
        return address == null ? null : new SupplierAddressView(address.line(language), address.comment(),
                address.located() ? new Location(address.lat(), address.lng()) : null);
    }
}
