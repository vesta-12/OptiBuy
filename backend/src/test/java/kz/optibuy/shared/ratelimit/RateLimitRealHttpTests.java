package kz.optibuy.shared.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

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
 * The limits and the body bound on the real Tomcat, over a real socket, with the production defaults (D-22) and no
 * trusted proxy: every request comes from 127.0.0.1, and nothing it writes in forwarding headers is believed.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "management.server.port=0",
        "optibuy.rate-limit.policies.auth-login-ip.limit=50", "optibuy.rate-limit.policies.auth-login-email.limit=10",
        "optibuy.rate-limit.policies.auth-register-ip.limit=10",
        "optibuy.security.cors-allowed-origins=https://app.example.kz"})
@Import(TestcontainersConfiguration.class)
class RateLimitRealHttpTests {

    private static final String PASSWORD = "correct horse battery staple";

    @LocalServerPort
    int port;

    @Autowired
    JdbcTemplate jdbc;

    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
    private final Map<String, String> cookies = new LinkedHashMap<>();

    @BeforeEach
    void freshCounters() throws Exception {
        // production windows (15 min, 1 h) are aligned to quarters of an hour; no test may straddle one (audit F2)
        RateLimitTestSupport.awaitRoomInWindow(jdbc, java.time.Duration.ofMinutes(15), java.time.Duration.ofSeconds(45));
        jdbc.update("delete from rate_limit_counter where policy like 'auth-%'");
        send("GET", "/api/auth/csrf", null, Map.of());
    }

    private HttpResponse<String> send(String method, String path, String json, Map<String, String> headers) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .method(method, json == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json));
        if (json != null) {
            request.header("Content-Type", "application/json");
        }
        if (!cookies.isEmpty()) {
            request.header("Cookie", String.join("; ", cookies.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).toList()));
        }
        if (cookies.containsKey("XSRF-TOKEN")) {
            request.header("X-XSRF-TOKEN", cookies.get("XSRF-TOKEN"));
        }
        headers.forEach(request::header);
        HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        for (String setCookie : response.headers().allValues("Set-Cookie")) {
            String pair = setCookie.substring(0, setCookie.indexOf(';'));
            cookies.put(pair.substring(0, pair.indexOf('=')), pair.substring(pair.indexOf('=') + 1));
        }
        return response;
    }

    private HttpResponse<String> login(String email, String password, Map<String, String> headers) throws Exception {
        return send("POST", "/api/auth/login", "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}", headers);
    }

    @Test
    void theRefusalOverRealHttp() throws Exception {
        String email = "real-" + UUID.randomUUID() + "@example.com";
        assertThat(send("POST", "/api/auth/register", "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD
                + "\",\"displayName\":\"Real\"}", Map.of()).statusCode()).isEqualTo(201);
        for (int i = 0; i < 10; i++) {
            assertThat(login(email, "wrong password", Map.of()).statusCode()).isEqualTo(401);
        }
        cookies.remove("OPTIBUY_SESSION");
        HttpResponse<String> refused = login(email, PASSWORD, Map.of("Origin", "https://app.example.kz", "Accept-Language", "kk"));

        assertThat(refused.statusCode()).isEqualTo(429);
        long remaining = jdbc.queryForObject("select (extract(epoch from max(expires_at) - clock_timestamp()) * 1000)::bigint "
                + "from rate_limit_counter where policy = 'auth-login-email'", Long.class);
        RateLimitChecks.retryAfter(refused.headers().firstValue("Retry-After").orElse(null), 15 * 60, remaining);
        assertThat(refused.headers().allValues("Retry-After")).hasSize(1);
        assertThat(refused.headers().firstValue("Content-Type")).hasValueSatisfying(type -> assertThat(type).startsWith("application/problem+json"));
        assertThat(refused.headers().firstValue("Content-Language")).hasValue("kk");
        assertThat(refused.headers().firstValue("Cache-Control")).hasValueSatisfying(value -> assertThat(value).contains("no-store"));
        assertThat(refused.headers().firstValue("X-Content-Type-Options")).hasValue("nosniff");
        assertThat(refused.headers().firstValue("Access-Control-Expose-Headers")).hasValueSatisfying(
                value -> assertThat(value).containsIgnoringCase("Retry-After"));
        assertThat(refused.headers().allValues("Set-Cookie")).noneMatch(cookie -> cookie.startsWith("OPTIBUY_SESSION="));
        assertThat((String) JsonPath.read(refused.body(), "$.code")).isEqualTo("RATE_LIMITED");
        assertThat((String) JsonPath.read(refused.body(), "$.detail")).isEqualTo("Сұраулар тым көп. Кейінірек қайталап көріңіз");
        assertThat(refused.body()).doesNotContain(email);
    }

    @Test
    void forwardingHeadersFromAnUntrustedConnectionChangeNothing() throws Exception {
        for (int i = 0; i < 50; i++) {
            login("spray-" + UUID.randomUUID() + "@example.com", "wrong password", Map.of("X-Forwarded-For", "198.51.100." + i));
        }
        assertThat(login("x-" + UUID.randomUUID() + "@example.com", PASSWORD,
                Map.of("X-Forwarded-For", "203.0.113.200", "X-Real-IP", "203.0.113.201", "Forwarded", "for=203.0.113.202"))
                .statusCode()).isEqualTo(429);
    }

    /** No Content-Length: Tomcat streams the chunks, the filter stops reading one byte past the limit. */
    @Test
    void aChunkedBodyOverTheLimitIsRefused() throws Exception {
        byte[] big = new byte[1024 * 1024 + 1];
        java.util.Arrays.fill(big, (byte) 'a');
        HttpResponse<String> response = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/auth/login"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(big))).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(413);
        assertThat((String) JsonPath.read(response.body(), "$.code")).isEqualTo("PAYLOAD_TOO_LARGE");
    }

    /**
     * A form sent with PUT is read in full by Spring's {@code formContentFilter}; the limit must come first (audit F1:
     * with the filter after it, 8 MB were read and the answer was {@code 403 CSRF_INVALID}).
     */
    @Test
    void aChunkedFormPutOverTheLimitIsRefusedBeforeAnyFilterReadsIt() throws Exception {
        byte[] form = ("a=" + "b".repeat(8 * 1024 * 1024)).getBytes(StandardCharsets.US_ASCII);
        HttpResponse<String> response = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/anything"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .PUT(HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(form))).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(413);
        assertThat((String) JsonPath.read(response.body(), "$.code")).isEqualTo("PAYLOAD_TOO_LARGE");
        assertThat(response.headers().firstValue("Cache-Control")).hasValue("no-store");
        assertThat(response.headers().firstValue("X-Content-Type-Options")).hasValue("nosniff");
    }

    /** A small chunked body is passed on intact: the login works. */
    @Test
    void aSmallChunkedBodyGoesThrough() throws Exception {
        String email = "chunk-" + UUID.randomUUID() + "@example.com";
        send("POST", "/api/auth/register", "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\",\"displayName\":\"C\"}", Map.of());
        byte[] body = ("{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}").getBytes(StandardCharsets.UTF_8);
        String request = "POST /api/auth/login HTTP/1.1\r\nHost: localhost\r\nContent-Type: application/json\r\n"
                + "Transfer-Encoding: chunked\r\nCookie: XSRF-TOKEN=" + cookies.get("XSRF-TOKEN") + "\r\nX-XSRF-TOKEN: "
                + cookies.get("XSRF-TOKEN") + "\r\nConnection: close\r\n\r\n";
        try (Socket socket = new Socket("localhost", port)) {
            OutputStream out = socket.getOutputStream();
            out.write(request.getBytes(StandardCharsets.US_ASCII));
            int half = body.length / 2;
            for (byte[] chunk : new byte[][] {java.util.Arrays.copyOfRange(body, 0, half), java.util.Arrays.copyOfRange(body, half, body.length)}) {
                out.write((Integer.toHexString(chunk.length) + "\r\n").getBytes(StandardCharsets.US_ASCII));
                out.write(chunk);
                out.write("\r\n".getBytes(StandardCharsets.US_ASCII));
            }
            out.write("0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
            out.flush();
            InputStream in = socket.getInputStream();
            String answer = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            assertThat(answer).startsWith("HTTP/1.1 200").contains(email);
        }
    }
}
