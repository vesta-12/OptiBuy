package kz.optibuy.shared.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

import com.jayway.jsonpath.JsonPath;

import kz.optibuy.TestcontainersConfiguration;

/** What MockMvc cannot show: the headers and the body of the new errors as Tomcat really writes them. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "management.server.port=0")
@Import({TestcontainersConfiguration.class, ApiErrorResponseTests.ProbeConfiguration.class})
class ApiErrorRealServerTests {

    private static final String PASSWORD = "correct horse battery staple";

    @LocalServerPort
    int port;

    private final HttpClient http = HttpClient.newHttpClient();
    private final Map<String, String> cookies = new LinkedHashMap<>();

    @Test
    void rateLimitedOverRealHttp() throws Exception {
        logIn();

        HttpResponse<String> response = send("GET", "/api/test-errors/rate-limited", null);

        assertThat(response.statusCode()).isEqualTo(429);
        assertThat(response.headers().allValues("Retry-After")).containsExactly("30");
        assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
                type -> assertThat(type).startsWith("application/problem+json"));
        assertThat(response.headers().firstValue("Cache-Control")).hasValueSatisfying(
                value -> assertThat(value).contains("no-store"));
        assertThat((String) JsonPath.read(response.body(), "$.code")).isEqualTo("RATE_LIMITED");
    }

    @Test
    void extraFieldsOverRealHttp() throws Exception {
        logIn();

        HttpResponse<String> response = send("GET", "/api/test-errors/empty-values", null);

        assertThat(response.statusCode()).isEqualTo(409);
        assertThat((Integer) JsonPath.read(response.body(), "$.attemptsLeft")).isZero();
        assertThat((Boolean) JsonPath.read(response.body(), "$.flag")).isFalse();
        assertThat(response.body()).contains("\"changedOfferIds\":[]");
    }

    /** Real bytes through real Tomcat: Kazakh letters must survive the way from the bundle to the client. */
    @Test
    void kazakhOverRealHttp() throws Exception {
        HttpResponse<String> response = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/auth/me"))
                .header("Accept-Language", "kk-KZ,ru;q=0.8").GET().build(), HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(401);
        assertThat((String) JsonPath.read(response.body(), "$.detail")).isEqualTo("Жүйеге кіру қажет");
        assertThat(response.headers().firstValue("Content-Language")).hasValue("kk");
        assertThat(response.headers().allValues("Vary").toString()).contains("Accept-Language");
    }

    /**
     * Found on the whole stack: the Nitro proxy sends {@code *} when the browser sends no language, and
     * Tomcat turns this and other odd values into a locale we have no bundle for. Spring Security asks our
     * message source with that locale before our handler runs, so this does not show in MockMvc.
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "*      | Требуется вход",
        "!!!    | Требуется вход",
        "x-foo  | Требуется вход",
        "123456789 | Требуется вход",
        "en     | Требуется вход",
        "*,kk   | Жүйеге кіру қажет",
        "kk-v0000001 | Жүйеге кіру қажет",
    })
    void oddLanguageValuesAreStillA401(String acceptLanguage, String detail) throws Exception {
        HttpResponse<String> response = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/auth/me"))
                .header("Accept-Language", acceptLanguage).GET().build(), HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(401);
        assertThat((String) JsonPath.read(response.body(), "$.detail")).isEqualTo(detail);
    }

    /** Rejected before any controller and rendered on the ERROR dispatch. */
    @Test
    void aRequestRefusedByTheFirewallIsLocalizedToo() throws Exception {
        HttpResponse<String> response = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/organizations;x=y"))
                .header("Accept-Language", "kk").GET().build(), HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat((String) JsonPath.read(response.body(), "$.detail")).isEqualTo("Сұрау дұрыс емес");
    }

    private void logIn() throws IOException, InterruptedException {
        String email = "real-error-" + UUID.randomUUID() + "@example.com";
        send("GET", "/api/auth/csrf", null);
        assertThat(send("POST", "/api/auth/register",
                "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\",\"displayName\":\"Real\"}").statusCode()).isEqualTo(201);
        assertThat(send("POST", "/api/auth/login",
                "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}").statusCode()).isEqualTo(200);
    }

    private HttpResponse<String> send(String method, String path, String json) throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (!cookies.isEmpty()) {
            request.header("Cookie", cookies.entrySet().stream().map(c -> c.getKey() + "=" + c.getValue()).collect(Collectors.joining("; ")));
        }
        if ("POST".equals(method)) {
            request.header("Content-Type", "application/json").header("X-XSRF-TOKEN", cookies.get("XSRF-TOKEN"))
                    .POST(HttpRequest.BodyPublishers.ofString(json));
        }
        HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        for (String header : response.headers().allValues("Set-Cookie")) {
            String pair = header.substring(0, header.indexOf(';'));
            cookies.put(pair.substring(0, pair.indexOf('=')), pair.substring(pair.indexOf('=') + 1));
        }
        return response;
    }
}
