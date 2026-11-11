package kz.optibuy.shared.idempotency;

import idempotencyprobe.IdempotencyProbe;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import com.jayway.jsonpath.JsonPath;

import kz.optibuy.TestcontainersConfiguration;

/**
 * Over real sockets and Tomcat: the browser's view, with CORS enabled for one origin. The preflight must allow
 * {@code Idempotency-Key}, and a request that carries it must go through CSRF, the session and the replay.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"management.server.port=0", "optibuy.security.cors-allowed-origins=https://app.optibuy.test"})
@Import({TestcontainersConfiguration.class, IdempotencyProbe.class})
class IdempotencyRealHttpTests {

    private static final String ORIGIN = "https://app.optibuy.test";

    @LocalServerPort
    int port;

    @Autowired
    JdbcTemplate jdbc;

    private final HttpClient http = HttpClient.newHttpClient();
    private final Map<String, String> cookies = new LinkedHashMap<>();
    private UUID organization;

    private HttpResponse<String> send(String method, String path, String body, Map<String, String> headers) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Accept", "application/json");
        if (!cookies.isEmpty()) {
            request.header("Cookie", cookies.entrySet().stream().map(c -> c.getKey() + "=" + c.getValue())
                    .collect(Collectors.joining("; ")));
        }
        if (!method.equals("GET") && !method.equals("OPTIONS") && cookies.containsKey("XSRF-TOKEN")) {
            request.header("X-XSRF-TOKEN", cookies.get("XSRF-TOKEN"));
        }
        headers.forEach(request::header);
        if (body != null) {
            request.header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(body));
        } else {
            request.method(method, HttpRequest.BodyPublishers.noBody());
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
        return response;
    }

    @BeforeEach
    void loggedInOwnerWithAnOrganization() throws Exception {
        send("GET", "/api/auth/csrf", null, Map.of());
        String email = "real-idempotency-" + UUID.randomUUID() + "@example.com";
        assertThat(send("POST", "/api/auth/register",
                "{\"email\":\"" + email + "\",\"password\":\"correct horse battery staple\",\"displayName\":\"Real\"}", Map.of())
                .statusCode()).isEqualTo(201);
        assertThat(send("POST", "/api/auth/login",
                "{\"email\":\"" + email + "\",\"password\":\"correct horse battery staple\"}", Map.of()).statusCode()).isEqualTo(200);
        HttpResponse<String> created = send("POST", "/api/organizations", "{\"name\":\"Real cafe\",\"type\":\"CAFE\"}", Map.of());
        organization = UUID.fromString(JsonPath.read(created.body(), "$.id"));
    }

    private String notes() {
        return IdempotencyProbe.BASE + "/real/organizations/" + organization + "/notes";
    }

    private int noteCount() {
        return jdbc.queryForObject("select count(*) from idempotency_probe.note where organization_id = ?", Integer.class, organization);
    }

    @Test
    void thePreflightAllowsTheHeaderForTheAllowedOriginOnly() throws Exception {
        Map<String, String> preflight = Map.of("Origin", ORIGIN, "Access-Control-Request-Method", "POST",
                "Access-Control-Request-Headers", "content-type,x-xsrf-token,idempotency-key");
        HttpResponse<String> allowed = send("OPTIONS", notes(), null, preflight);
        assertThat(allowed.statusCode()).isEqualTo(200);
        assertThat(allowed.headers().firstValue("Access-Control-Allow-Origin")).contains(ORIGIN);
        assertThat(allowed.headers().firstValue("Access-Control-Allow-Headers").orElseThrow().toLowerCase(Locale.ROOT))
                .contains("idempotency-key", "x-xsrf-token", "content-type");

        HttpResponse<String> foreign = send("OPTIONS", notes(), null, Map.of("Origin", "https://evil.test",
                "Access-Control-Request-Method", "POST", "Access-Control-Request-Headers", "idempotency-key"));
        assertThat(foreign.statusCode()).isEqualTo(403);
        assertThat(foreign.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();

        HttpResponse<String> otherHeader = send("OPTIONS", notes(), null, Map.of("Origin", ORIGIN,
                "Access-Control-Request-Method", "POST", "Access-Control-Request-Headers", "idempotency-key,authorization"));
        // Spring answers with the allowed subset; the browser then refuses to send the header that is not listed
        assertThat(otherHeader.headers().firstValue("Access-Control-Allow-Headers").orElse("").toLowerCase(Locale.ROOT))
                .contains("idempotency-key").doesNotContain("authorization");
    }

    @Test
    void aCrossOriginRequestWithTheKeyRunsOnceAndIsReplayed() throws Exception {
        String key = UUID.randomUUID().toString();
        Map<String, String> headers = Map.of("Origin", ORIGIN, IdempotencyKey.HEADER, key);
        String body = "{\"text\":\"milk\",\"hold\":false,\"fail\":false,\"crash\":false}";

        HttpResponse<String> first = send("POST", notes(), body, headers);
        HttpResponse<String> retry = send("POST", notes(), body, headers);

        assertThat(first.statusCode()).isEqualTo(201);
        assertThat(retry.statusCode()).isEqualTo(201);
        assertThat(retry.body()).isEqualTo(first.body());
        assertThat(retry.headers().firstValue("Location")).isEqualTo(first.headers().firstValue("Location"));
        assertThat(retry.headers().firstValue("Content-Type")).contains("application/json");
        assertThat(retry.headers().firstValue("Access-Control-Allow-Origin")).contains(ORIGIN);
        assertThat(noteCount()).isEqualTo(1);
    }

    @Test
    void overRealHttpTheHeaderIsStillRequiredAndCsrfStillApplies() throws Exception {
        String body = "{\"text\":\"milk\",\"hold\":false,\"fail\":false,\"crash\":false}";
        HttpResponse<String> missing = send("POST", notes(), body, Map.of());
        assertThat(missing.statusCode()).isEqualTo(400);
        assertThat(JsonPath.<String>read(missing.body(), "$.code")).isEqualTo("BAD_REQUEST");

        String token = cookies.remove("XSRF-TOKEN");
        HttpResponse<String> noCsrf = send("POST", notes(), body, Map.of(IdempotencyKey.HEADER, UUID.randomUUID().toString()));
        cookies.put("XSRF-TOKEN", token);
        assertThat(noCsrf.statusCode()).isEqualTo(403);
        assertThat(JsonPath.<String>read(noCsrf.body(), "$.code")).isEqualTo("CSRF_INVALID");

        assertThat(noteCount()).isZero();
    }
}
