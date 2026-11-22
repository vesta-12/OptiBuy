package kz.optibuy.shared.geo;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The geocoder of 2GIS: {@code GET /3.0/items/geocode?q=...&fields=items.point&key=...}. The key is a secret and is in the
 * URL, so no error and no log line repeats the URL. A point outside Almaty is discarded.
 */
public final class TwoGisGeocoder implements Geocoder {

    public static final String DEFAULT_BASE_URL = "https://catalog.api.2gis.com";

    /** One HTTP GET; a test replaces it. The exception text must not hold the URL. */
    @FunctionalInterface
    public interface Fetch {
        String get(String url, Duration timeout) throws IOException;
    }

    private static final Logger log = LoggerFactory.getLogger(TwoGisGeocoder.class);

    private final Fetch fetch;
    private final JsonMapper json;
    private final String apiKey;
    private final String baseUrl;

    public TwoGisGeocoder(Fetch fetch, JsonMapper json, String apiKey, String baseUrl) {
        this.fetch = fetch;
        this.json = json;
        this.apiKey = apiKey.strip();
        this.baseUrl = baseUrl == null || baseUrl.isBlank() ? DEFAULT_BASE_URL : baseUrl.strip();
    }

    /** The real call over the JDK client: no redirects, and the exception texts never carry the URL. */
    public static Fetch jdkFetch() {
        HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(2)).build();
        return (url, timeout) -> {
            try {
                HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(timeout)
                        .header("Accept", "application/json").header("User-Agent", "OptiBuy/1.0").GET().build();
                HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (response.statusCode() / 100 != 2) {
                    throw new IOException("HTTP " + response.statusCode());
                }
                return response.body();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("interrupted");
            } catch (IllegalArgumentException e) {
                throw new IOException("bad request");
            }
        };
    }

    @Override
    public Optional<GeoPoint> locate(String addressLine, Duration timeout) {
        if (addressLine == null || addressLine.isBlank()) {
            return Optional.empty();
        }
        String url = baseUrl + "/3.0/items/geocode?q=" + URLEncoder.encode(addressLine, StandardCharsets.UTF_8)
                + "&fields=items.point&key=" + URLEncoder.encode(apiKey, StandardCharsets.UTF_8);
        try {
            return parse(fetch.get(url, timeout));
        } catch (IOException | RuntimeException e) {
            // never the message of the exception: some clients put the URL there, and the URL holds the key
            log.debug("The 2GIS geocoder gave no point: {}", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    /** The first item with a point inside Almaty of a geocoder answer. Package-private for the test on a saved sample. */
    Optional<GeoPoint> parse(String body) {
        JsonNode root = json.readTree(body);
        if (root.path("meta").path("code").asInt(200) != 200) {
            return Optional.empty();
        }
        for (JsonNode item : root.path("result").path("items")) {
            JsonNode point = item.path("point");
            if (!point.path("lat").isNumber() || !point.path("lon").isNumber()) {
                continue;
            }
            GeoPoint found = new GeoPoint(new BigDecimal(point.path("lat").asString()), new BigDecimal(point.path("lon").asString()));
            if (found.inAlmaty()) {
                return Optional.of(found);
            }
        }
        return Optional.empty();
    }
}
