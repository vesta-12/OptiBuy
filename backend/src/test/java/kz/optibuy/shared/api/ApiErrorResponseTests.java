package kz.optibuy.shared.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.jayway.jsonpath.JsonPath;

import jakarta.validation.constraints.Size;

import kz.optibuy.IntegrationTestSupport;

/**
 * The new errors as a client sees them: the real security chain and the application's own JSON
 * configuration, through a controller that exists only in this test. No production endpoint raises
 * them yet; that comes with the idempotency, rate limiting and invitation tasks.
 */
@Import(ApiErrorResponseTests.ProbeConfiguration.class)
public class ApiErrorResponseTests extends IntegrationTestSupport {

    private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000042");
    private static final String PROBE = "/api/test-errors";

    enum Missing { BRANCH, ITEMS }

    // ---------------------------------------------------------------- the new statuses

    @Test
    void gone() throws Exception {
        ResultActions result = probe("/gone");

        result.andExpect(status().isGone())
                .andExpect(jsonPath("$.status").value(410))
                .andExpect(jsonPath("$.title").value("Gone"))
                .andExpect(jsonPath("$.code").value("INVITATION_EXPIRED"))
                .andExpect(jsonPath("$.detail").value("Приглашение истекло или отозвано"))
                .andExpect(jsonPath("$.instance").value(PROBE + "/gone"));
        assertProblem(result, "title", "status", "detail", "instance", "code");
    }

    @Test
    void idempotencyKeyReused() throws Exception {
        ResultActions result = probe("/idempotency");

        result.andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.title").value("Unprocessable Content"))
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"))
                .andExpect(jsonPath("$.detail").value("Этот Idempotency-Key уже использован с другим запросом"));
        assertProblem(result, "title", "status", "detail", "instance", "code");
    }

    @Test
    void rateLimitedWithRetryAfter() throws Exception {
        ResultActions result = probe("/rate-limited");

        result.andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "30"))
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.title").value("Too Many Requests"))
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"));
        assertProblem(result, "title", "status", "detail", "instance", "code");
    }

    @Test
    void retryAfterIsOneHeaderInWholeSeconds() throws Exception {
        ResultActions result = probe("/rate-limited-fraction");

        result.andExpect(header().string("Retry-After", "2"));
        assertThat(result.andReturn().getResponse().getHeaders("Retry-After")).hasSize(1);
    }

    @Test
    void forbiddenWithItsOwnCode() throws Exception {
        ResultActions result = probe("/forbidden-own-code");

        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("EMAIL_NOT_VERIFIED"));
        assertProblem(result, "title", "status", "detail", "instance", "code");
    }

    // ---------------------------------------------------------------- extra fields

    @Test
    void extraFieldsHaveTheNamesAndTypesOfTheContract() throws Exception {
        ResultActions result = probe("/extra-fields");

        result.andExpect(status().isConflict())
                .andExpect(jsonPath("$.attemptsLeft").value(3))
                .andExpect(jsonPath("$.purchaseId").value(ID.toString()))
                .andExpect(jsonPath("$.missing[0]").value("BRANCH"))
                .andExpect(jsonPath("$.missing[1]").value("ITEMS"))
                .andExpect(jsonPath("$.changedOfferIds[0]").value(ID.toString()))
                .andExpect(jsonPath("$.itemId").value(ID.toString()))
                .andExpect(jsonPath("$.id").value(ID.toString()));
        assertThat(JsonPath.<Object>read(body(result), "$.attemptsLeft")).isInstanceOf(Integer.class);
        assertProblem(result, "title", "status", "detail", "instance", "code",
                "attemptsLeft", "purchaseId", "missing", "changedOfferIds", "itemId", "id");
    }

    /** Zero attempts and an empty list are values: a JSON setting that hides "empty" would lose them. */
    @Test
    void zeroFalseAndEmptyValuesAreSent() throws Exception {
        ResultActions result = probe("/empty-values");

        result.andExpect(jsonPath("$.attemptsLeft").value(0))
                .andExpect(jsonPath("$.flag").value(false))
                .andExpect(jsonPath("$.changedOfferIds").isEmpty());
        assertProblem(result, "title", "status", "detail", "instance", "code", "attemptsLeft", "flag", "changedOfferIds");
    }

    @Test
    void anOptionalFieldThatWasNotAddedIsAbsent() throws Exception {
        probe("/gone")
                .andExpect(jsonPath("$.purchaseId").doesNotExist())
                .andExpect(jsonPath("$.errors").doesNotExist());
        assertThat(body(probe("/gone"))).doesNotContain("null");
    }

    // ---------------------------------------------------------------- security

    @Test
    void anonymousCallerGetsTheUsual401AndNeverTheHandlersError() throws Exception {
        ResultActions result = newClient().get(PROBE + "/rate-limited");

        result.andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(header().doesNotExist("Retry-After"));
    }

    @Test
    void csrfIsCheckedBeforeTheHandlerRuns() throws Exception {
        TestUser user = registerAndLogin("probe-csrf");

        user.client().postWithoutCsrf(PROBE + "/post-gone", Map.of())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
        // the positive control: the same request with a token reaches the handler
        user.client().post(PROBE + "/post-gone", Map.of())
                .andExpect(status().isGone());
    }

    @Test
    void securityHeadersStayOnTheNewErrors() throws Exception {
        probe("/rate-limited")
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Cache-Control", containsString("no-store")));
    }

    @Test
    void anUnexpectedErrorExposesNothing() throws Exception {
        ResultActions result = probe("/boom");

        result.andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.detail").value("Внутренняя ошибка сервера"))
                .andExpect(content().string(not(containsString("password_hash"))))
                .andExpect(content().string(not(containsString("IllegalState"))))
                .andExpect(content().string(not(containsString("at kz."))));
        assertProblem(result, "title", "status", "detail", "instance", "code");
    }

    @Test
    void aServerErrorWithItsOwnCodeKeepsIt() throws Exception {
        ResultActions result = probe("/unavailable");

        result.andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("MAIL_UNAVAILABLE"));
        assertProblem(result, "title", "status", "detail", "instance", "code");
    }

    /** A programming mistake while building the error is a generic 500, not whatever was being attempted. */
    @Test
    void aBadPropertyBecomesAGeneric500() throws Exception {
        ResultActions result = probe("/reserved-property");

        result.andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.detail").value("Внутренняя ошибка сервера"))
                .andExpect(content().string(not(containsString("is reserved"))))
                .andExpect(content().string(not(containsString("HACKED"))));
        assertProblem(result, "title", "status", "detail", "instance", "code");
    }

    // ---------------------------------------------------------------- helpers

    private ResultActions probe(String path) throws Exception {
        return registerAndLogin("probe").client().get(PROBE + path);
    }

    private static void assertProblem(ResultActions result, String... fields) throws Exception {
        result.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        Map<String, Object> problem = JsonPath.read(body(result), "$");
        // B0-10 (D-24): every problem names the id of its request, the same as the response header
        String requestId = result.andReturn().getResponse().getHeader("X-Request-Id");
        assertThat(requestId).isNotBlank();
        assertThat(problem).containsEntry("requestId", requestId);
        assertThat(problem.keySet()).containsExactlyInAnyOrder(
                java.util.stream.Stream.concat(java.util.Arrays.stream(fields), java.util.stream.Stream.of("requestId"))
                        .toArray(String[]::new));
    }

    @TestConfiguration(proxyBeanMethods = false)
    @Import(ProbeController.class)
    public static class ProbeConfiguration {
    }

    @RestController
    @RequestMapping(PROBE)
    static class ProbeController {

        @GetMapping("/method-validation")
        void methodValidation(@RequestParam @Size(max = 3) String q) {
        }

        @GetMapping("/gone")
        void gone() {
            throw ApiException.gone("INVITATION_EXPIRED", "The invitation has expired");
        }

        @PostMapping("/post-gone")
        void postGone() {
            throw ApiException.gone("INVITATION_EXPIRED", "The invitation has expired");
        }

        @GetMapping("/idempotency")
        void idempotency() {
            throw ApiException.idempotencyKeyReused();
        }

        @GetMapping("/rate-limited")
        void rateLimited() {
            throw ApiException.rateLimited(Duration.ofSeconds(30));
        }

        @GetMapping("/rate-limited-fraction")
        void rateLimitedFraction() {
            throw ApiException.rateLimited(Duration.ofMillis(1500));
        }

        @GetMapping("/forbidden-own-code")
        void forbiddenOwnCode() {
            throw ApiException.of(HttpStatus.FORBIDDEN, "EMAIL_NOT_VERIFIED", "Confirm your e-mail first");
        }

        @GetMapping("/extra-fields")
        void extraFields() {
            throw ApiException.conflict("SOME_CONFLICT", "Something clashes")
                    .withProperty("attemptsLeft", 3)
                    .withProperty("purchaseId", ID)
                    .withProperty("missing", List.of(Missing.BRANCH, Missing.ITEMS))
                    .withProperty("changedOfferIds", List.of(ID))
                    .withProperty("itemId", ID)
                    .withProperty("id", ID);
        }

        @GetMapping("/empty-values")
        void emptyValues() {
            throw ApiException.conflict("SOME_CONFLICT", "Something clashes")
                    .withProperty("attemptsLeft", 0)
                    .withProperty("flag", false)
                    .withProperty("changedOfferIds", List.of());
        }

        @GetMapping("/boom")
        void boom() {
            throw new IllegalStateException("select password_hash from user_account");
        }

        @GetMapping("/unavailable")
        void unavailable() {
            throw ApiException.of(HttpStatus.SERVICE_UNAVAILABLE, "MAIL_UNAVAILABLE", "Try again later");
        }

        @GetMapping("/reserved-property")
        void reservedProperty() {
            throw ApiException.conflict("SOME_CONFLICT", "Something clashes").withProperty("code", "HACKED");
        }
    }
}
