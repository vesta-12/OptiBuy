package kz.optibuy.shared.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.servlet.http.Cookie;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;

import kz.optibuy.IntegrationTest;
import tools.jackson.databind.json.JsonMapper;

/**
 * The limits on the real login and registration, through the whole filter chain (MockMvc), with the production
 * defaults of D-22. {@code 172.30.0.10} plays the Nitro proxy; every other remote address is a client talking to
 * the backend directly.
 */
@IntegrationTest
@TestPropertySource(properties = {
        "optibuy.rate-limit.policies.auth-login-ip.limit=50", "optibuy.rate-limit.policies.auth-login-email.limit=10",
        "optibuy.rate-limit.policies.auth-register-ip.limit=10",
        "optibuy.rate-limit.trusted-proxies=" + AuthRateLimitHttpTests.PROXY,
        "optibuy.security.cors-allowed-origins=" + AuthRateLimitHttpTests.ORIGIN})
class AuthRateLimitHttpTests {

    static final String PROXY = "172.30.0.10";
    static final String ORIGIN = "https://app.example.kz";
    static final String PASSWORD = "correct horse battery staple";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcTemplate jdbc;

    private String csrf;

    @BeforeEach
    void freshCountersAndToken() throws Exception {
        // production windows (15 min, 1 h) are aligned to quarters of an hour; no test may straddle one (audit F2)
        RateLimitTestSupport.awaitRoomInWindow(jdbc, java.time.Duration.ofMinutes(15), java.time.Duration.ofSeconds(45));
        jdbc.update("delete from rate_limit_counter where policy like 'auth-%'");
        csrf = mockMvc.perform(get("/api/auth/csrf")).andReturn().getResponse().getCookie("XSRF-TOKEN").getValue();
    }

    private static String address() {
        UUID random = UUID.randomUUID();
        return "198.51." + (random.getLeastSignificantBits() & 0x7F) + "." + (1 + (random.getMostSignificantBits() & 0x7F));
    }

    private MockHttpServletRequestBuilder withCsrf(MockHttpServletRequestBuilder request) {
        return request.cookie(new Cookie("XSRF-TOKEN", csrf)).header("X-XSRF-TOKEN", csrf);
    }

    private MockHttpServletResponse send(MockHttpServletRequestBuilder request, String remote) throws Exception {
        return mockMvc.perform(request.with(r -> {
            r.setRemoteAddr(remote);
            return r;
        })).andReturn().getResponse();
    }

    private MockHttpServletResponse login(String email, String password, String remote, String... forwardedFor) throws Exception {
        MockHttpServletRequestBuilder request = withCsrf(post("/api/auth/login")).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", password)));
        for (String hop : forwardedFor) {
            request.header("X-Forwarded-For", hop);
        }
        return send(request, remote);
    }

    private MockHttpServletResponse register(String email, String remote) throws Exception {
        return send(withCsrf(post("/api/auth/register")).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "password", PASSWORD, "displayName", "Rate Limit"))), remote);
    }

    private String registered() throws Exception {
        String email = "rl-" + UUID.randomUUID() + "@example.com";
        assertThat(register(email, address()).getStatus()).isEqualTo(201);
        return email;
    }

    private long remainingMillis(String policy) {
        return jdbc.queryForObject("select (extract(epoch from max(expires_at) - clock_timestamp()) * 1000)::bigint "
                + "from rate_limit_counter where policy = ?", Long.class, policy);
    }

    private Integer totalHits(String policy) {
        return jdbc.queryForObject("select coalesce(sum(hits), 0)::int from rate_limit_counter where policy = ?", Integer.class, policy);
    }

    private static void assertRateLimited(MockHttpServletResponse response, String language, String text) throws Exception {
        assertThat(response.getStatus()).isEqualTo(429);
        assertThat(response.getContentType()).startsWith("application/problem+json");
        assertThat(response.getHeader("Content-Language")).isEqualTo(language);
        assertThat(response.getHeader("Cache-Control")).contains("no-store");
        String body = response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat((String) JsonPath.read(body, "$.code")).isEqualTo("RATE_LIMITED");
        assertThat((String) JsonPath.read(body, "$.detail")).isEqualTo(text);
        assertThat((Integer) JsonPath.read(body, "$.status")).isEqualTo(429);
        assertThat(response.getCookie("OPTIBUY_SESSION")).isNull();
    }

    @Test
    void theEleventhLoginForOneEmailIsRefusedWhateverTheAddressAndTheRightPasswordDoesNotHelp() throws Exception {
        String email = registered();
        for (int i = 0; i < 10; i++) {
            assertThat(login(email, "wrong password " + i, address()).getStatus()).isEqualTo(401);
        }
        MockHttpServletResponse refused = login(email, PASSWORD, address());
        assertRateLimited(refused, "ru", "Слишком много запросов. Повторите позже");
        RateLimitChecks.retryAfter(refused.getHeader("Retry-After"), 15 * 60, remainingMillis("auth-login-email"));
        // the right password did not log in: no session cookie, no user in the answer
        assertThat(refused.getHeaders("Set-Cookie")).noneMatch(cookie -> cookie.startsWith("OPTIBUY_SESSION="));
        assertThat(refused.getContentAsString()).doesNotContain(email);
        assertThat(totalHits("auth-login-email")).isEqualTo(10);
    }

    @Test
    void aSuccessfulLoginCountsToo() throws Exception {
        String email = registered();
        for (int i = 0; i < 10; i++) {
            assertThat(login(email, PASSWORD, address()).getStatus()).isEqualTo(200);
        }
        assertThat(login(email, PASSWORD, address()).getStatus()).isEqualTo(429);
    }

    /** An unknown e-mail is limited exactly like a registered one, so the answers tell nothing about accounts. */
    @Test
    void unknownAndRegisteredEmailsGetTheSameAnswers() throws Exception {
        String known = registered();
        String unknown = "nobody-" + UUID.randomUUID() + "@example.com";
        List<String> knownAnswers = new ArrayList<>();
        List<String> unknownAnswers = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            knownAnswers.add(answer(login(known, "wrong password", address())));
            unknownAnswers.add(answer(login(unknown, "wrong password", address())));
        }
        assertThat(knownAnswers).isEqualTo(unknownAnswers);
        assertThat(knownAnswers.get(9)).startsWith("401 ");
        assertThat(knownAnswers.get(10)).startsWith("429 ");
    }

    private static String answer(MockHttpServletResponse response) throws Exception {
        String body = response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        return response.getStatus() + " " + JsonPath.read(body, "$.code") + " " + JsonPath.read(body, "$.detail")
                + " " + (response.getHeader("Retry-After") == null ? "-" : "retry");
    }

    @Test
    void theEmailIsNormalizedLikeTheAccount() throws Exception {
        String email = registered();
        String upper = "  " + email.toUpperCase(java.util.Locale.ROOT) + " ";
        for (int i = 0; i < 10; i++) {
            login(i % 2 == 0 ? email : upper, "wrong password", address());
        }
        assertThat(login(email, PASSWORD, address()).getStatus()).isEqualTo(429);
    }

    @Test
    void theFiftyFirstLoginFromOneAddressIsRefusedAndOtherAddressesAreNot() throws Exception {
        String client = address();
        for (int i = 0; i < 50; i++) {
            assertThat(login("spray-" + i + "-" + UUID.randomUUID() + "@example.com", "wrong password", client).getStatus())
                    .isEqualTo(401);
        }
        MockHttpServletResponse refused = login(registered(), PASSWORD, client);
        assertRateLimited(refused, "ru", "Слишком много запросов. Повторите позже");
        assertThat(login(registered(), PASSWORD, address()).getStatus()).isEqualTo(200);
    }

    /** A client talking to the backend directly cannot reset its limit with forwarding headers. */
    @Test
    void forgedForwardingHeadersDoNotResetTheLimit() throws Exception {
        String client = "203.0.113.77";
        for (int i = 0; i < 50; i++) {
            login("forge-" + i + "-" + UUID.randomUUID() + "@example.com", "wrong password", client, "198.51.100." + i);
        }
        for (String forged : List.of("198.51.100.200", "172.30.0.10", "10.0.0.1, 198.51.100.201", "unknown")) {
            assertThat(login(registered(), PASSWORD, client, forged).getStatus()).as(forged).isEqualTo(429);
        }
        MockHttpServletResponse realIp = send(withCsrf(post("/api/auth/login")).contentType(MediaType.APPLICATION_JSON)
                .header("X-Real-IP", "198.51.100.202").header("Forwarded", "for=198.51.100.202")
                .content(json.writeValueAsString(Map.of("email", registered(), "password", PASSWORD))), client);
        assertThat(realIp.getStatus()).isEqualTo(429);
    }

    /** Behind the proxy every client has its own counter; they are not all lumped together as the proxy. */
    @Test
    void behindTheTrustedProxyEachClientIsCountedApart() throws Exception {
        String client = address();
        for (int i = 0; i < 50; i++) {
            login("proxied-" + i + "-" + UUID.randomUUID() + "@example.com", "wrong password", PROXY, client);
        }
        assertThat(login(registered(), PASSWORD, PROXY, client).getStatus()).isEqualTo(429);
        // what the client wrote left of the proxy's entry changes nothing
        assertThat(login(registered(), PASSWORD, PROXY, "6.6.6.6, " + client).getStatus()).isEqualTo(429);
        assertThat(login(registered(), PASSWORD, PROXY, address()).getStatus()).isEqualTo(200);
        assertThat(jdbc.queryForObject("select count(*) from rate_limit_counter where policy = 'auth-login-ip'", Integer.class))
                .isGreaterThanOrEqualTo(2);
    }

    @Test
    void theEleventhRegistrationFromOneAddressIsRefusedAndCreatesNoAccount() throws Exception {
        String client = address();
        for (int i = 0; i < 10; i++) {
            assertThat(register("reg-" + UUID.randomUUID() + "@example.com", client).getStatus()).isEqualTo(201);
        }
        String email = "reg-refused-" + UUID.randomUUID() + "@example.com";
        MockHttpServletResponse refused = register(email, client);
        assertRateLimited(refused, "ru", "Слишком много запросов. Повторите позже");
        RateLimitChecks.retryAfter(refused.getHeader("Retry-After"), 60 * 60, remainingMillis("auth-register-ip"));
        assertThat(jdbc.queryForObject("select count(*) from user_account where email = ?", Integer.class, email)).isZero();
        assertThat(register(email, address()).getStatus()).isEqualTo(201);
    }

    /** {@code EMAIL_TAKEN} answers are limited too: probing addresses by registration costs the same. */
    @Test
    void probingByRegistrationIsLimited() throws Exception {
        String taken = registered();
        String client = address();
        for (int i = 0; i < 10; i++) {
            assertThat(register(taken, client).getStatus()).isEqualTo(409);
        }
        assertThat(register(taken, client).getStatus()).isEqualTo(429);
    }

    @Test
    void theRefusalIsInKazakhWhenAskedFor() throws Exception {
        String email = registered();
        for (int i = 0; i < 10; i++) {
            login(email, "wrong password", address());
        }
        MockHttpServletResponse refused = send(withCsrf(post("/api/auth/login")).contentType(MediaType.APPLICATION_JSON)
                .header("Accept-Language", "kk")
                .content(json.writeValueAsString(Map.of("email", email, "password", PASSWORD))), address());
        assertRateLimited(refused, "kk", "Сұраулар тым көп. Кейінірек қайталап көріңіз");
    }

    /** CSRF is checked first: a request without the token is refused as before and uses up nothing. */
    @Test
    void aRequestWithoutCsrfIsRefusedAsBeforeAndNotCounted() throws Exception {
        String email = registered();
        String client = address();
        for (int i = 0; i < 20; i++) {
            MockHttpServletResponse response = send(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("email", email, "password", PASSWORD))), client);
            assertThat(response.getStatus()).isEqualTo(403);
            assertThat((String) JsonPath.read(response.getContentAsString(), "$.code")).isEqualTo("CSRF_INVALID");
        }
        assertThat(totalHits("auth-login-email")).isZero();
        assertThat(totalHits("auth-login-ip")).isZero();
        assertThat(login(email, PASSWORD, client).getStatus()).isEqualTo(200);
    }

    /** An invalid body is refused by validation before any password work and is not counted. */
    @Test
    void anInvalidBodyIsRefusedAsBeforeAndNotCounted() throws Exception {
        String client = address();
        for (int i = 0; i < 20; i++) {
            MockHttpServletResponse response = send(withCsrf(post("/api/auth/login")).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"\",\"password\":\"\"}"), client);
            assertThat(response.getStatus()).isEqualTo(400);
        }
        assertThat(totalHits("auth-login-ip")).isZero();
    }

    @Test
    void aPreflightIsNotCounted() throws Exception {
        for (int i = 0; i < 60; i++) {
            MockHttpServletResponse preflight = send(options("/api/auth/login").header("Origin", ORIGIN)
                    .header("Access-Control-Request-Method", "POST")
                    .header("Access-Control-Request-Headers", "content-type,x-xsrf-token"), "203.0.113.90");
            assertThat(preflight.getStatus()).isEqualTo(200);
        }
        assertThat(totalHits("auth-login-ip")).isZero();
    }

    @Test
    void anAllowedOriginCanReadRetryAfter() throws Exception {
        String email = registered();
        for (int i = 0; i < 10; i++) {
            login(email, "wrong password", address());
        }
        MockHttpServletResponse refused = send(withCsrf(post("/api/auth/login")).contentType(MediaType.APPLICATION_JSON)
                .header("Origin", ORIGIN).content(json.writeValueAsString(Map.of("email", email, "password", PASSWORD))), address());
        assertThat(refused.getStatus()).isEqualTo(429);
        assertThat(refused.getHeader("Access-Control-Allow-Origin")).isEqualTo(ORIGIN);
        assertThat(refused.getHeader("Access-Control-Expose-Headers")).containsIgnoringCase("Retry-After");
    }

    @Test
    void otherRoutesAreNotLimited() throws Exception {
        String client = address();
        for (int i = 0; i < 80; i++) {
            assertThat(send(get("/api/auth/csrf"), client).getStatus()).isEqualTo(200);
            assertThat(send(get("/api/auth/me"), client).getStatus()).isEqualTo(401);
        }
        assertThat(jdbc.queryForObject("select count(*) from rate_limit_counter where policy like 'auth-%'", Integer.class)).isZero();
    }
}
