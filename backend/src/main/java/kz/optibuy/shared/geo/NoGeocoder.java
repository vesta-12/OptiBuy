package kz.optibuy.shared.geo;

import java.time.Duration;
import java.util.Optional;

/** The geocoder when no key is configured: nothing is found, the map then looks for the address text. */
public final class NoGeocoder implements Geocoder {

    @Override
    public Optional<GeoPoint> locate(String addressLine, Duration timeout) {
        return Optional.empty();
    }
}
