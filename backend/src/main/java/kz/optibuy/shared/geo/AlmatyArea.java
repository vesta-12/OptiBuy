package kz.optibuy.shared.geo;

import java.math.BigDecimal;

/**
 * The bounding box of Almaty (D-37): the only city of the MVP. A point outside it is not a location of an address, whoever
 * sent it. The same numbers are in the migration {@code V015__supplier_address.sql}; {@code AlmatyAreaTests} keeps them equal.
 */
public final class AlmatyArea {

    public static final BigDecimal MIN_LAT = new BigDecimal("42.9");
    public static final BigDecimal MAX_LAT = new BigDecimal("43.6");
    public static final BigDecimal MIN_LNG = new BigDecimal("76.6");
    public static final BigDecimal MAX_LNG = new BigDecimal("77.3");

    private AlmatyArea() {
    }

    public static boolean contains(BigDecimal lat, BigDecimal lng) {
        return lat != null && lng != null && lat.compareTo(MIN_LAT) >= 0 && lat.compareTo(MAX_LAT) <= 0
                && lng.compareTo(MIN_LNG) >= 0 && lng.compareTo(MAX_LNG) <= 0;
    }
}
