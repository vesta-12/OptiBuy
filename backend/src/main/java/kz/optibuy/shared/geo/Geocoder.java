package kz.optibuy.shared.geo;

import java.time.Duration;
import java.util.Optional;

/**
 * Finds the coordinates of an address (D-37). A network call: never made inside a database transaction. An empty answer
 * means "not found, or the service did not answer in time"; it is never an error for the caller.
 */
public interface Geocoder {

    /** @return a point inside Almaty, or empty */
    Optional<GeoPoint> locate(String addressLine, Duration timeout);
}
