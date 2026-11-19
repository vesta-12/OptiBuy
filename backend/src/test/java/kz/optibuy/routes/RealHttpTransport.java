package kz.optibuy.routes;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.http.HttpMethod;

import kz.optibuy.ApiClient;
import tools.jackson.databind.json.JsonMapper;

/** Real sockets, Tomcat and cookies: nothing here knows about the inside of the application. */
public final class RealHttpTransport implements RouteTransport {

    private final String baseUrl;
    private final JsonMapper json;
    private final HttpClient http = HttpClient.newHttpClient();

    public RealHttpTransport(int port, JsonMapper json) {
        this.baseUrl = "http://localhost:" + port;
        this.json = json;
    }

    @Override
    public Session newSession() {
        Map<String, String> cookies = new LinkedHashMap<>();
        return new Session() {
            @Override
            public Answer call(HttpMethod method, String uri, Object body, Csrf csrf, Map<String, String> headers) {
                try {
                    if (csrf == Csrf.VALID && !cookies.containsKey("XSRF-TOKEN")) {
                        send(HttpMethod.GET, "/api/auth/csrf", null, null, Map.of());
                    }
                    String token = switch (csrf) {
                        case VALID -> cookies.get("XSRF-TOKEN");
                        case MISSING -> null;
                        case WRONG -> "not-the-token";
                    };
                    return send(method, uri, body, token, headers);
                } catch (Exception e) {
                    throw new IllegalStateException(method + " " + uri + " did not produce a response", e);
                }
            }

            private Answer send(HttpMethod method, String uri, Object body, String token, Map<String, String> headers)
                    throws Exception {
                HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(baseUrl + uri))
                        .header("Accept", "application/json");
                if (!cookies.isEmpty()) {
                    request.header("Cookie", cookies.entrySet().stream()
                            .map(cookie -> cookie.getKey() + "=" + cookie.getValue()).collect(Collectors.joining("; ")));
                }
                if (token != null && method != HttpMethod.GET) {
                    request.header("X-XSRF-TOKEN", token);
                }
                headers.forEach(request::header);
                if (body instanceof ApiClient.FilePart part) {
                    String boundary = "----route" + java.util.UUID.randomUUID();
                    java.io.ByteArrayOutputStream multipart = new java.io.ByteArrayOutputStream();
                    for (java.util.Map.Entry<String, String> field : part.fields().entrySet()) {
                        multipart.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + field.getKey()
                                + "\"\r\n\r\n" + field.getValue() + "\r\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    }
                    multipart.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + part.name() + "\"; filename=\""
                            + part.filename() + "\"\r\nContent-Type: " + part.contentType() + "\r\n\r\n")
                            .getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    multipart.write(part.content());
                    multipart.write(("\r\n--" + boundary + "--\r\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    request.header("Content-Type", "multipart/form-data; boundary=" + boundary)
                            .method(method.name(), HttpRequest.BodyPublishers.ofByteArray(multipart.toByteArray()));
                } else if (body != null) {
                    request.header("Content-Type", "application/json")
                            .method(method.name(), HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
                } else {
                    request.method(method.name(), HttpRequest.BodyPublishers.noBody());
                }
                HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
                for (String header : response.headers().allValues("Set-Cookie")) {
                    String pair = header.contains(";") ? header.substring(0, header.indexOf(';')) : header;
                    String name = pair.substring(0, pair.indexOf('=')).strip();
                    String value = pair.substring(pair.indexOf('=') + 1).strip();
                    if (value.isEmpty() || header.toLowerCase(Locale.ROOT).contains("max-age=0")) {
                        cookies.remove(name);
                    } else {
                        cookies.put(name, value);
                    }
                }
                return new Answer(response.statusCode(), response.body(), null);
            }
        };
    }
}
