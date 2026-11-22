package kz.optibuy.shared.geo;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import tools.jackson.databind.json.JsonMapper;

/** The geocoder is on iff the 2GIS key is set (D-37). */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(GeoProperties.class)
class GeoConfig {

    @Bean
    Geocoder geocoder(GeoProperties properties, JsonMapper json) {
        if (properties.twogisKey().isEmpty()) {
            return new NoGeocoder();
        }
        return new TwoGisGeocoder(TwoGisGeocoder.jdkFetch(), json, properties.twogisKey(), properties.twogisBaseUrl());
    }
}
