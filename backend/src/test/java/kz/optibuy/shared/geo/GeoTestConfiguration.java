package kz.optibuy.shared.geo;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** The geocoder of the tests has no network (D-37): the fake replaces the real one. Imported by {@code @IntegrationTest}. */
@TestConfiguration(proxyBeanMethods = false)
public class GeoTestConfiguration {

    @Bean
    @Primary
    public FakeGeocoder fakeGeocoder() {
        return new FakeGeocoder();
    }
}
