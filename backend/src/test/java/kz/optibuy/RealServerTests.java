package kz.optibuy;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

import com.jayway.jsonpath.JsonPath;

import tools.jackson.databind.json.JsonMapper;

/**
 * Talks to a real embedded Tomcat over real HTTP, because two things cannot be seen through
 * MockMvc: the attributes of the cookies as the container writes them, and the second (management)
 * port of the actuator.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "management.server.port=0")
@Import(TestcontainersConfiguration.class)
class RealServerTests {

    private static final String PASSWORD = "correct horse battery staple";

    @LocalServerPort
    int port;

    @LocalManagementPort
    int managementPort;

    @Autowired
    JsonMapper json;

    private final HttpClient http = HttpClient.newHttpClient();

    // ---------------------------------------------------------------- session and cookies

    @Test
    void fullSessionFlowOverRealHttp() throws Exception {
        Map<String, String> jar = new LinkedHashMap<>();
        String email = "real-" + UUID.randomUUID() + "@example.com";

        Reply csrf = send("GET", main("/api/auth/csrf"), null, jar);
        assertThat(csrf.status()).isEqualTo(200);
        assertCsrfCookieAttributes(csrf.setCookie("XSRF-TOKEN").getFirst());

        Reply registered = send("POST", main("/api/auth/register"),
                Map.of("email", email, "password", PASSWORD, "displayName", "Real"), jar);
        assertThat(registered.status()).isEqualTo(201);

        Reply login = send("POST", main("/api/auth/login"), Map.of("email", email, "password", PASSWORD), jar);
        assertThat(login.status()).isEqualTo(200);

        List<String> sessionCookies = login.setCookie("OPTIBUY_SESSION");
        assertThat(sessionCookies).hasSize(1);
        String session = sessionCookies.getFirst().toLowerCase(Locale.ROOT);
        assertThat(session).contains("httponly", "samesite=lax", "secure", "path=/");
        assertThat(session).doesNotContain("max-age", "expires"); // a browser-session cookie
        // the CSRF token is rotated by the login and the new cookie is delivered in the same response
        assertThat(login.setCookie("XSRF-TOKEN")).isNotEmpty();
        assertCsrfCookieAttributes(login.setCookie("XSRF-TOKEN").getLast());

        Reply me = send("GET", main("/api/auth/me"), null, jar);
        assertThat(me.status()).isEqualTo(200);
        assertThat((String) JsonPath.read(me.body(), "$.email")).isEqualTo(email);

        Reply logout = send("POST", main("/api/auth/logout"), null, jar);
        assertThat(logout.status()).isEqualTo(204);
        assertThat(logout.setCookie("OPTIBUY_SESSION")).isNotEmpty()
                .allSatisfy(header -> assertThat(header.toLowerCase(Locale.ROOT)).contains("max-age=0"));
        assertThat(jar).doesNotContainKey("OPTIBUY_SESSION");
        assertThat(send("GET", main("/api/auth/me"), null, jar).status()).isEqualTo(401);
    }

    @Test
    void sessionCookieIsOnlyNamedOptibuySession() throws Exception {
        Map<String, String> jar = new LinkedHashMap<>();
        String email = "name-" + UUID.randomUUID() + "@example.com";
        send("POST", main("/api/auth/register"), Map.of("email", email, "password", PASSWORD, "displayName", "N"), jar);

        send("POST", main("/api/auth/login"), Map.of("email", email, "password", PASSWORD), jar);

        assertThat(jar.keySet()).contains("OPTIBUY_SESSION", "XSRF-TOKEN").doesNotContain("SESSION", "JSESSIONID");
    }

    @Test
    void requestsRejectedByTheFirewallAreReportedAsProblemJson() throws Exception {
        // a path parameter (";") is refused by Spring Security's StrictHttpFirewall before any controller runs
        Reply reply = send("GET", main("/api/organizations;x=y"), null, new LinkedHashMap<>());

        assertThat(reply.status()).isEqualTo(400);
        assertThat(reply.contentType()).startsWith("application/problem+json");
        assertThat((String) JsonPath.read(reply.body(), "$.code")).isEqualTo("BAD_REQUEST");
        assertThat(reply.body()).doesNotContain("Exception").doesNotContain("firewall");
        // B0-10: the error dispatch of the container keeps the id the request got before it was refused
        assertThat(reply.requestId()).isNotBlank();
        assertThat((String) JsonPath.read(reply.body(), "$.requestId")).isEqualTo(reply.requestId());
    }

    @Test
    void everyResponseOverRealHttpCarriesARequestId() throws Exception {
        Reply csrf = send("GET", main("/api/auth/csrf"), null, new LinkedHashMap<>());
        Reply anonymous = send("GET", main("/api/organizations"), null, new LinkedHashMap<>());
        Reply unknown = send("GET", main("/nothing-here"), null, new LinkedHashMap<>());

        for (Reply reply : List.of(csrf, anonymous, unknown)) {
            assertThat(reply.requestId()).as(reply.toString()).matches("[0-9a-f-]{36}");
        }
        assertThat((String) JsonPath.read(anonymous.body(), "$.requestId")).isEqualTo(anonymous.requestId());
        assertThat(csrf.requestId()).isNotEqualTo(anonymous.requestId());
    }

    // ---------------------------------------------------------------- actuator

    @Test
    void healthIsReachableOnTheManagementPortWithoutDetails() throws Exception {
        Reply health = send("GET", management("/actuator/health"), null, new LinkedHashMap<>());

        assertThat(health.status()).isEqualTo(200);
        assertThat(health.body()).contains("\"status\":\"UP\"")
                .doesNotContain("components").doesNotContain("details").doesNotContain("diskSpace")
                .doesNotContain("postgres").doesNotContain("jdbc");
        assertThat(send("GET", management("/actuator/health/liveness"), null, new LinkedHashMap<>()).status())
                .isEqualTo(200);
        assertThat(send("GET", management("/actuator/health/readiness"), null, new LinkedHashMap<>()).status())
                .isEqualTo(200);
    }

    @Test
    void healthIsNotExposedOnTheMainPort() throws Exception {
        for (String path : List.of("/actuator/health", "/actuator/health/liveness", "/actuator")) {
            Reply reply = send("GET", main(path), null, new LinkedHashMap<>());

            assertThat(reply.status()).as(path).isEqualTo(401);
            assertThat(reply.body()).as(path).doesNotContain("\"UP\"");
        }
    }

    @Test
    void noOtherEndpointIsExposed() throws Exception {
        for (String path : List.of("/actuator", "/actuator/info", "/actuator/env", "/actuator/beans",
                "/actuator/mappings", "/actuator/loggers", "/actuator/heapdump",
                "/actuator/configprops", "/actuator/sessions", "/actuator/threaddump", "/actuator/prometheus")) {
            Reply reply = send("GET", management(path), null, new LinkedHashMap<>());

            assertThat(reply.status()).as(path).isIn(401, 403, 404);
        }
    }

    /** B0-10: the queue metrics, read-only, on the management port only. */
    @Test
    void theOutboundQueueMetricsAreReadableOnTheManagementPortOnly() throws Exception {
        Reply messages = send("GET", management("/actuator/metrics/optibuy.outbound.messages?tag=status:FAILED"), null,
                new LinkedHashMap<>());
        Reply age = send("GET", management("/actuator/metrics/optibuy.outbound.oldest.waiting.age"), null,
                new LinkedHashMap<>());
        Reply attempts = send("GET", management("/actuator/metrics/optibuy.outbound.attempts"), null, new LinkedHashMap<>());

        assertThat(messages.status()).isEqualTo(200);
        assertThat((Double) JsonPath.read(messages.body(), "$.measurements[0].value")).isGreaterThanOrEqualTo(0);
        assertThat(age.status()).isEqualTo(200);
        assertThat(attempts.status()).isEqualTo(200);
        assertThat(send("GET", main("/actuator/metrics"), null, new LinkedHashMap<>()).status()).isEqualTo(401);
        assertThat(send("GET", main("/actuator/metrics/optibuy.outbound.messages"), null, new LinkedHashMap<>()).status())
                .isEqualTo(401);
    }

    @Test
    void theApiIsNotServedOnTheManagementPort() throws Exception {
        Reply reply = send("GET", management("/api/auth/csrf"), null, new LinkedHashMap<>());

        assertThat(reply.status()).isNotEqualTo(200);
    }

    // ---------------------------------------------------------------- helpers

    private static void assertCsrfCookieAttributes(String header) {
        String cookie = header.toLowerCase(Locale.ROOT);
        assertThat(cookie).contains("samesite=lax", "secure", "path=/");
        assertThat(cookie).doesNotContain("httponly");
    }

    private URI main(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private URI management(String path) {
        return URI.create("http://localhost:" + managementPort + path);
    }

    /** One request with browser-like cookies; state-changing requests carry the XSRF-TOKEN cookie value as header. */
    private Reply send(String method, URI uri, Object body, Map<String, String> jar) throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(uri).header("Accept", "application/json");
        if (!"GET".equals(method) && !jar.containsKey("XSRF-TOKEN")) {
            remember(jar, http.send(HttpRequest.newBuilder(main("/api/auth/csrf")).GET().build(),
                    HttpResponse.BodyHandlers.ofString()));
        }
        if (!jar.isEmpty()) {
            request.header("Cookie", String.join("; ", jar.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).toList()));
        }
        if (!"GET".equals(method)) {
            request.header("X-XSRF-TOKEN", jar.get("XSRF-TOKEN"));
        }
        if (body != null) {
            request.header("Content-Type", "application/json");
            request.method(method, HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        } else {
            request.method(method, HttpRequest.BodyPublishers.noBody());
        }
        HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        remember(jar, response);
        return new Reply(response.statusCode(), response.headers().firstValue("Content-Type").orElse(""),
                response.headers().allValues("Set-Cookie"), response.body(),
                response.headers().firstValue("X-Request-Id").orElse(null));
    }

    private static void remember(Map<String, String> jar, HttpResponse<String> response) {
        for (String header : response.headers().allValues("Set-Cookie")) {
            String pair = header.contains(";") ? header.substring(0, header.indexOf(';')) : header;
            String name = pair.substring(0, pair.indexOf('='));
            String value = pair.substring(pair.indexOf('=') + 1);
            if (value.isEmpty() || header.toLowerCase(Locale.ROOT).contains("max-age=0")) {
                jar.remove(name);
            } else {
                jar.put(name, value);
            }
        }
    }

    private record Reply(int status, String contentType, List<String> setCookies, String body, String requestId) {

        List<String> setCookie(String name) {
            return setCookies.stream().filter(header -> header.startsWith(name + "=")).toList();
        }
    }
}
