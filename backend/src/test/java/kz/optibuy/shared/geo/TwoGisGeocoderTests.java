package kz.optibuy.shared.geo;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

/** The 2GIS geocoder (D-37) on a saved answer and on a fake transport: no network. */
class TwoGisGeocoderTests {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Duration TIMEOUT = Duration.ofSeconds(3);

    @Test
    void readsTheFirstPointOfASavedAnswer() throws Exception {
        String sample = Files.readString(Path.of("src/test/resources/geo/2gis-geocode.json"), StandardCharsets.UTF_8);
        TwoGisGeocoder geocoder = new TwoGisGeocoder((url, timeout) -> sample, JSON, "secret-key", null);

        GeoPoint point = geocoder.locate("Алматы, проспект Абая 150", TIMEOUT).orElseThrow();

        assertThat(point.lat()).isEqualByComparingTo("43.238912");
        assertThat(point.lng()).isEqualByComparingTo("76.910734");
    }

    @Test
    void asksTheGeocodeEndpointWithThePointFieldAndTheKey() {
        List<String> urls = new ArrayList<>();
        TwoGisGeocoder geocoder = new TwoGisGeocoder((url, timeout) -> {
            urls.add(url);
            return "{\"meta\":{\"code\":200},\"result\":{\"items\":[]}}";
        }, JSON, "secret-key", null);

        assertThat(geocoder.locate("Алматы, ул. Абая 10", TIMEOUT)).isEmpty();

        URI uri = URI.create(urls.getFirst());
        assertThat(uri.getHost()).isEqualTo("catalog.api.2gis.com");
        assertThat(uri.getPath()).isEqualTo("/3.0/items/geocode");
        assertThat(URLDecoder.decode(uri.getRawQuery(), StandardCharsets.UTF_8))
                .contains("q=Алматы, ул. Абая 10").contains("fields=items.point").contains("key=secret-key");
    }

    @Test
    void aPointOutsideAlmatyIsDiscardedAndTheNextOneIsTried() {
        String body = "{\"meta\":{\"code\":200},\"result\":{\"items\":["
                + "{\"point\":{\"lat\":51.1694,\"lon\":71.4491}},"
                + "{\"point\":{\"lat\":43.25,\"lon\":76.95}}]}}";
        TwoGisGeocoder geocoder = new TwoGisGeocoder((url, timeout) -> body, JSON, "k", null);

        assertThat(geocoder.locate("x", TIMEOUT).orElseThrow().lat()).isEqualByComparingTo("43.25");
        assertThat(new TwoGisGeocoder((url, timeout) -> "{\"meta\":{\"code\":200},\"result\":{\"items\":[{\"point\":{\"lat\":51.1,\"lon\":71.4}}]}}",
                JSON, "k", null).locate("x", TIMEOUT)).isEmpty();
    }

    @Test
    void anyFailureIsNoPointAndNeverAnError() {
        assertThat(new TwoGisGeocoder((url, timeout) -> {
            throw new IOException("HTTP 500");
        }, JSON, "k", null).locate("x", TIMEOUT)).isEmpty();
        assertThat(new TwoGisGeocoder((url, timeout) -> "not json", JSON, "k", null).locate("x", TIMEOUT)).isEmpty();
        assertThat(new TwoGisGeocoder((url, timeout) -> "{\"meta\":{\"code\":403},\"result\":{}}", JSON, "k", null)
                .locate("x", TIMEOUT)).isEmpty();
        assertThat(new TwoGisGeocoder((url, timeout) -> {
            throw new IllegalStateException("boom");
        }, JSON, "k", null).locate("x", TIMEOUT)).isEmpty();
        assertThat(new TwoGisGeocoder((url, timeout) -> "{}", JSON, "k", null).locate("  ", TIMEOUT)).isEmpty();
    }

    @Test
    void noKeyMeansNoGeocoder() {
        GeoConfigProbe probe = new GeoConfigProbe();
        assertThat(probe.of("")).isInstanceOf(NoGeocoder.class);
        assertThat(probe.of("some-key")).isInstanceOf(TwoGisGeocoder.class);
        assertThat(new NoGeocoder().locate("Алматы, Абая 10", TIMEOUT)).isEmpty();
    }

    /** The wiring of {@link GeoConfig}, which is package-private. */
    private static final class GeoConfigProbe {
        Geocoder of(String key) {
            return new GeoConfig().geocoder(new GeoProperties(key, ""), JSON);
        }
    }
}
