package kz.optibuy.shared.logging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.jayway.jsonpath.JsonPath;

import kz.optibuy.ApiClient;
import kz.optibuy.IntegrationTestSupport;
import tools.jackson.databind.JsonNode;

/**
 * B0-10 as a client and an operator see it, on the real filter chain: the id of every response and problem, the one
 * log line per request, and masking in the JSON that actually reaches the console. A controller that exists only in
 * this test writes personal data into the logs on purpose.
 */
@Import(RequestLoggingTests.ProbeConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class RequestLoggingTests extends IntegrationTestSupport {

    private static final String PROBE = "/api/test-logging";
    private static final String UUID_FORMAT = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";

    // ---------------------------------------------------------------- the id

    @Test
    void everyResponseGetsAnIdOfItsOwn() throws Exception {
        ResultActions first = newClient().get("/api/auth/csrf").andExpect(status().isOk());
        ResultActions second = newClient().get("/api/auth/csrf").andExpect(status().isOk());

        assertThat(idOf(first)).matches(UUID_FORMAT);
        assertThat(idOf(second)).matches(UUID_FORMAT).isNotEqualTo(idOf(first));
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc", "trace-01.A_b", "0f8e2c1a-9a43-4c1e-8f43-2a4c8c1d7e55"})
    void aPlainIdOfTheClientIsKept(String id) throws Exception {
        assertThat(idOf(newClient().withHeader(RequestIds.HEADER, id).get("/api/auth/csrf"))).isEqualTo(id);
    }

    @ParameterizedTest
    @ValueSource(strings = {"two words", "x\"y", "ид-запроса", "a/b", "{json}"})
    void anyOtherIdOfTheClientIsReplaced(String id) throws Exception {
        assertThat(idOf(newClient().withHeader(RequestIds.HEADER, id).get("/api/auth/csrf"))).matches(UUID_FORMAT);
    }

    @Test
    void anOverlongIdOfTheClientIsReplaced() throws Exception {
        assertThat(idOf(newClient().withHeader(RequestIds.HEADER, "x".repeat(65)).get("/api/auth/csrf")))
                .matches(UUID_FORMAT);
    }

    @Test
    void everyKindOfProblemNamesTheIdOfItsResponse() throws Exception {
        TestUser user = registerAndLogin("b010-problems");
        List<ResultActions> problems = List.of(
                newClient().get("/api/organizations").andExpect(status().isUnauthorized()),
                user.client().postWithoutCsrf("/api/organizations", Map.of("name", "X", "type", "CAFE"))
                        .andExpect(status().isForbidden()),
                user.client().get("/api/organizations/" + UUID.randomUUID()).andExpect(status().isNotFound()),
                user.client().post("/api/organizations", Map.of("type", "CAFE")).andExpect(status().isBadRequest()),
                user.client().postRaw("/api/organizations", "{not json").andExpect(status().isBadRequest()),
                user.client().postRaw("/api/organizations", "\"" + "a".repeat(1024 * 1024 + 10) + "\"")
                        .andExpect(status().isPayloadTooLarge()),
                user.client().get(PROBE + "/fail").andExpect(status().isInternalServerError()));

        for (ResultActions problem : problems) {
            String id = idOf(problem);
            assertThat(id).matches(UUID_FORMAT);
            assertThat((String) JsonPath.read(body(problem), "$.requestId")).isEqualTo(id);
        }
    }

    @Test
    void theClientsIdComesBackInTheProblem() throws Exception {
        ResultActions problem = newClient().withHeader(RequestIds.HEADER, "support-case-17").get("/api/organizations")
                .andExpect(status().isUnauthorized());

        assertThat((String) JsonPath.read(body(problem), "$.requestId")).isEqualTo("support-case-17");
    }

    // ---------------------------------------------------------------- the request log

    @Test
    void oneLinePerRequestWithTheRouteAndNeitherQueryNorPath(CapturedOutput output) throws Exception {
        TestUser user = registerAndLogin("b010-line");
        UUID organization = UUID.randomUUID();
        ResultActions result = user.client().get("/api/organizations/" + organization + "?q=anna@mail.kz&token=t0k3n")
                .andExpect(status().isNotFound());

        JsonNode line = requestLine(output, idOf(result));
        assertThat(line.at("/log/level").asString()).isEqualTo("INFO");
        assertThat(line.at("/http/request/method").asString()).isEqualTo("GET");
        assertThat(line.at("/http/route").asString()).isEqualTo("/api/organizations/{organizationId}");
        assertThat(line.at("/http/response/status_code").asInt()).isEqualTo(404);
        assertThat(line.at("/event/duration").asLong()).isPositive();
        assertThat(line.at("/user/id").asString()).isEqualTo(user.id().toString());
        assertThat(line.at("/message").asString()).isEqualTo(
                "GET /api/organizations/{organizationId} 404 " + line.at("/event/duration").asLong() / 1_000_000 + " ms");
        assertThat(line.toString()).doesNotContain(organization.toString(), "anna", "t0k3n", "q=");
    }

    @Test
    void aPathNoRouteMatchedIsNotWrittenDown(CapturedOutput output) throws Exception {
        TestUser user = registerAndLogin("b010-unmatched");
        ResultActions result = user.client().get("/api/no-such-route/anna@mail.kz/+77011234567")
                .andExpect(status().isNotFound());

        JsonNode line = requestLine(output, idOf(result));
        // the catch-all pattern of the static resources, or none at all: a constant either way, never the client's text
        assertThat(line.at("/http/route").asString()).isIn("/**", RequestLogFilter.UNMATCHED);
        assertThat(line.toString()).doesNotContain("no-such-route", "anna", "+77011234567");
        assertThat(output.getAll()).doesNotContain("anna@mail.kz", "+77011234567");
    }

    @Test
    void theLineOfAnAnonymousRequestHasNoUser(CapturedOutput output) throws Exception {
        ResultActions result = newClient().get("/api/organizations").andExpect(status().isUnauthorized());

        JsonNode line = requestLine(output, idOf(result));
        assertThat(line.at("/user/id").isMissingNode()).isTrue();
        assertThat(line.at("/http/response/status_code").asInt()).isEqualTo(401);
    }

    @Test
    void theLinesOfLoginAndLogoutNameTheUser(CapturedOutput output) throws Exception {
        TestUser user = registerAndLogin("b010-login");
        ApiClient client = newClient();
        ResultActions login = client.post("/api/auth/login", Map.of("email", user.email(), "password", PASSWORD))
                .andExpect(status().isOk());
        ResultActions logout = client.post("/api/auth/logout", null).andExpect(status().isNoContent());

        assertThat(requestLine(output, idOf(login)).at("/user/id").asString()).isEqualTo(user.id().toString());
        assertThat(requestLine(output, idOf(logout)).at("/user/id").asString()).isEqualTo(user.id().toString());
        assertThat(output.getAll()).doesNotContain(user.email());
    }

    @Test
    void everyLineWrittenDuringARequestCarriesItsIdAndUser(CapturedOutput output) throws Exception {
        TestUser user = registerAndLogin("b010-inner");
        ResultActions result = user.client().get(PROBE + "/talk").andExpect(status().isOk());
        String id = idOf(result);

        List<JsonNode> lines = lines(output).stream()
                .filter(line -> line.at("/log/logger").asString().equals(Probe.class.getName())).toList();
        assertThat(lines).hasSize(3).allSatisfy(line -> {
            assertThat(line.at("/http/request/id").asString()).isEqualTo(id);
            assertThat(line.at("/user/id").asString()).isEqualTo(user.id().toString());
        });
    }

    @Test
    void nothingOfTheRequestStaysOnTheThreadAfterwards() throws Exception {
        registerAndLogin("b010-thread").client().get(PROBE + "/talk").andExpect(status().isOk());

        assertThat(org.slf4j.MDC.getCopyOfContextMap()).satisfiesAnyOf(
                map -> assertThat(map).isNull(),
                map -> assertThat(map).doesNotContainKeys(RequestIds.MDC_KEY, LogContext.USER_ID));
    }

    // ---------------------------------------------------------------- masking in the real output

    @Test
    void personalDataAndSecretsAreMaskedInMessagesAndStackTraces(CapturedOutput output) throws Exception {
        TestUser user = registerAndLogin("b010-mask");
        ResultActions failure = user.client().get(PROBE + "/fail").andExpect(status().isInternalServerError());
        user.client().get(PROBE + "/talk").andExpect(status().isOk());

        String all = output.getAll();
        assertThat(all).doesNotContain("anna.k@mail.kz", "+77011234567", "701 123 45 67", "hunter2", "s3ss10n",
                "opaque-token-77", "kv-secret-42", "mdc-s3ss10n", "boris@corp.kz", user.email());
        assertThat(all).contains("a***@mail.kz", "+7********67", "password=***");
        JsonNode error = lines(output).stream()
                .filter(line -> idOf(failure).equals(line.at("/http/request/id").asString(null)))
                .filter(line -> line.at("/log/level").asString().equals("ERROR"))
                .findFirst().orElseThrow();
        assertThat(error.at("/error/stack_trace").asString()).contains("IllegalStateException", "a***@mail.kz")
                .doesNotContain("anna.k@mail.kz");
        // the client learns nothing of it
        assertThat(body(failure)).doesNotContain("anna", "IllegalStateException");
    }

    @Test
    void everyLineOfTheConsoleIsOneJsonObject(CapturedOutput output) throws Exception {
        registerAndLogin("b010-json").client().get(PROBE + "/talk").andExpect(status().isOk());

        List<String> logLines = output.getAll().lines().filter(line -> line.startsWith("{\"@timestamp\"")).toList();
        assertThat(logLines).isNotEmpty();
        for (String line : logLines) {
            JsonNode node = json.readTree(line);
            assertThat(node.at("/ecs/version").isMissingNode()).as(line).isFalse();
        }
    }

    // ---------------------------------------------------------------- helpers

    private static String idOf(ResultActions result) {
        String id = result.andReturn().getResponse().getHeader(RequestIds.HEADER);
        assertThat(id).as("X-Request-Id").isNotBlank();
        return id;
    }

    private List<JsonNode> lines(CapturedOutput output) {
        return output.getAll().lines().filter(line -> line.startsWith("{")).map(json::readTree).toList();
    }

    private JsonNode requestLine(CapturedOutput output, String id) {
        List<JsonNode> found = lines(output).stream()
                .filter(line -> RequestLogFilter.LOGGER.equals(line.at("/log/logger").asString(null)))
                .filter(line -> id.equals(line.at("/http/request/id").asString(null)))
                .toList();
        assertThat(found).as("request log lines of " + id).hasSize(1);
        return found.getFirst();
    }

    @TestConfiguration(proxyBeanMethods = false)
    @Import(Probe.class)
    static class ProbeConfiguration {
    }

    @RestController
    @RequestMapping(PROBE)
    static class Probe {

        private static final Logger log = LoggerFactory.getLogger(Probe.class);

        @GetMapping(value = "/talk", produces = MediaType.APPLICATION_JSON_VALUE)
        Map<String, String> talk() {
            log.info("contact anna.k@mail.kz, phone +77011234567 or 8 701 123 45 67, password=hunter2");
            log.warn("Cookie: OPTIBUY_SESSION=s3ss10n; Authorization: Bearer opaque-token-77");
            // audit A3: a secret by the name of its field, and a value that is not a string
            Object contact = new Object() {
                @Override
                public String toString() {
                    return "boris@corp.kz";
                }
            };
            try (LogContext.Scope ignored = LogContext.with("session.id", "mdc-s3ss10n")) {
                log.atInfo().addKeyValue("password", "kv-secret-42").addKeyValue("contact", contact).log("fields");
            }
            return Map.of("ok", "yes");
        }

        @GetMapping("/fail")
        Map<String, String> fail() {
            throw new IllegalStateException("duplicate key (email)=(anna.k@mail.kz)");
        }
    }
}
