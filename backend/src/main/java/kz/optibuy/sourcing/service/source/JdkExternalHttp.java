package kz.optibuy.sourcing.service.source;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

/** {@link ExternalHttp} over the JDK client. No redirects, and the exception texts never carry the URL. */
public final class JdkExternalHttp implements ExternalHttp {

    private final HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(4)).build();

    @Override
    public String get(String url, Map<String, String> headers, Duration timeout) throws IOException {
        return send(builder(url, headers, timeout).GET().build());
    }

    @Override
    public String postJson(String url, Map<String, String> headers, String json, Duration timeout) throws IOException {
        return send(builder(url, headers, timeout).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8)).build());
    }

    private static HttpRequest.Builder builder(String url, Map<String, String> headers, Duration timeout) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url)).timeout(timeout)
                .header("Accept", "application/json").header("User-Agent", "OptiBuy/1.0");
        headers.forEach(builder::header);
        return builder;
    }

    private String send(HttpRequest request) throws IOException {
        try {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() / 100 != 2) {
                throw new StatusException(response.statusCode());
            }
            return response.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted");
        } catch (IllegalArgumentException e) {
            throw new IOException("bad request");
        }
    }
}
