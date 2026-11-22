package kz.optibuy.shared.geo;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** A point on the map, to the scale of the database columns (6 decimals, about 10 cm). */
public record GeoPoint(BigDecimal lat, BigDecimal lng) {

    public static final int SCALE = 6;

    public GeoPoint {
        lat = lat.setScale(SCALE, RoundingMode.HALF_UP);
        lng = lng.setScale(SCALE, RoundingMode.HALF_UP);
    }

    public boolean inAlmaty() {
        return AlmatyArea.contains(lat, lng);
    }
}
