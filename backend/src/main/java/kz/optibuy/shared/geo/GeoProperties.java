package kz.optibuy.shared.geo;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings of {@code optibuy.geo.*} (D-37).
 *
 * @param twogisKey the 2GIS key ({@code TWOGIS_API_KEY}, the same as of the search for suppliers); empty: no geocoding
 * @param twogisBaseUrl the host of the 2GIS catalog API; empty: the public one
 */
@ConfigurationProperties("optibuy.geo")
public record GeoProperties(String twogisKey, String twogisBaseUrl) {

    public GeoProperties {
        twogisKey = twogisKey == null ? "" : twogisKey.strip();
        twogisBaseUrl = twogisBaseUrl == null ? "" : twogisBaseUrl.strip();
    }
}
