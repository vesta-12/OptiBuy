package kz.optibuy.shared.i18n;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

import kz.optibuy.ApiClient;
import kz.optibuy.IntegrationTestSupport;
import kz.optibuy.shared.api.ApiErrorResponseTests;

/**
 * The language of errors through the real security chain and the real configuration. Requests are
 * valid (session, CSRF token, existing object), so that a 403 or 404 is about access and nothing else.
 * The expected texts are written out and not read from the bundles, so that a wrong text fails.
 */
@Import(ApiErrorResponseTests.ProbeConfiguration.class)
class LocalizedErrorResponseTests extends IntegrationTestSupport {

    private static final String PROBE = "/api/test-errors";

    // ---------------------------------------------------------------- which language

    @ParameterizedTest(name = "[{0}] -> {1}")
    @CsvSource(delimiter = '|', value = {
        "ru                | ru | Требуется вход",
        "ru-RU             | ru | Требуется вход",
        "kk                | kk | Жүйеге кіру қажет",
        "kk-KZ             | kk | Жүйеге кіру қажет",
        "kk-KZ,ru;q=0.8    | kk | Жүйеге кіру қажет",
        "ru;q=0.5,kk;q=0.9 | kk | Жүйеге кіру қажет",
        "en                | ru | Требуется вход",
        "en-US,en;q=0.9    | ru | Требуется вход",
        "ru;q=0            | kk | Жүйеге кіру қажет",
        "!!!               | ru | Требуется вход",
    })
    void theHeaderChoosesTheLanguage(String acceptLanguage, String language, String detail) throws Exception {
        ResultActions result = newClient().withHeader("Accept-Language", acceptLanguage).get("/api/auth/me");

        result.andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.detail").value(detail))
                .andExpect(header().string("Content-Language", language));
        assertProblem(result, "title", "status", "detail", "instance", "code");
    }

    @Test
    void withoutAHeaderTheAnswerIsInRussian() throws Exception {
        newClient().get("/api/auth/me")
                .andExpect(jsonPath("$.detail").value("Требуется вход"))
                .andExpect(header().string("Content-Language", "ru"));
    }

    // ---------------------------------------------------------------- 400 and validation

    @Test
    void validationInRussian() throws Exception {
        ResultActions result = newClient().withHeader("Accept-Language", "ru").post("/api/auth/register",
                Map.of("email", "not-an-email", "password", "short", "displayName", " "));

        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.detail").value("Запрос не прошёл проверку"))
                .andExpect(jsonPath("$.errors[0].field").value("displayName"))
                .andExpect(jsonPath("$.errors[0].message").value("Поле не должно быть пустым"))
                .andExpect(jsonPath("$.errors[1].field").value("email"))
                .andExpect(jsonPath("$.errors[1].message").value("Неверный формат e-mail"))
                .andExpect(jsonPath("$.errors[2].field").value("password"))
                .andExpect(jsonPath("$.errors[2].message").value("Пароль должен содержать не менее 12 символов"));
        assertProblem(result, "title", "status", "detail", "instance", "code", "errors");
    }

    @Test
    void validationInKazakh() throws Exception {
        ResultActions result = newClient().withHeader("Accept-Language", "kk").post("/api/auth/register",
                Map.of("email", "not-an-email", "password", "short", "displayName", " "));

        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Сұрау тексеруден өтпеді"))
                .andExpect(jsonPath("$.errors[0].message").value("Өріс бос болмауы керек"))
                .andExpect(jsonPath("$.errors[1].message").value("E-mail пішімі қате"))
                .andExpect(jsonPath("$.errors[2].message").value("Құпиясөз кемінде 12 таңбадан тұруы керек"))
                .andExpect(content().string(not(containsString("must"))))
                .andExpect(content().string(not(containsString("size"))));
    }

    @Test
    void aConstraintWithItsOwnMessageIsLocalizedToo() throws Exception {
        newClient().withHeader("Accept-Language", "ru").post("/api/auth/register",
                Map.of("email", uniqueEmail("long"), "password", "x".repeat(73), "displayName", "Name"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("password"))
                .andExpect(jsonPath("$.errors[0].message").value("Значение не должно быть длиннее 72 байт в UTF-8"));
    }

    @Test
    void malformedBody() throws Exception {
        newClient().withHeader("Accept-Language", "kk").postRaw("/api/auth/register", "{\"email\": ")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"))
                .andExpect(jsonPath("$.detail").value("Сұрау денесі жоқ, дұрыс JSON емес немесе мәннің түрі қате"));
    }

    @Test
    void anUnknownSortFieldNamesTheFieldInTheText() throws Exception {
        TestUser user = registerAndLogin("i18n-sort");
        UUID orgId = createOrganization(user, "Sort", "CAFE");

        user.client().withHeader("Accept-Language", "ru").get("/api/organizations/" + orgId + "/members?sort=secret,asc")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_SORT"))
                .andExpect(jsonPath("$.detail").value(containsString("Сортировка по полю «secret» не поддерживается. Доступные поля:")));
    }

    @Test
    void aWrongPathVariableNamesTheValueInTheText() throws Exception {
        TestUser user = registerAndLogin("i18n-type");

        user.client().withHeader("Accept-Language", "ru").get("/api/organizations/not-a-uuid")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message").value("Недопустимое значение «not-a-uuid»"));
    }

    // ---------------------------------------------------------------- 401

    @Test
    void wrongPassword() throws Exception {
        TestUser user = registerAndLogin("i18n-login");

        newClient().withHeader("Accept-Language", "kk").post("/api/auth/login", Map.of("email", user.email(), "password", "wrong password here"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
                .andExpect(jsonPath("$.detail").value("E-mail немесе құпиясөз қате"));
    }

    // ---------------------------------------------------------------- 403

    @Test
    void missingCsrfToken() throws Exception {
        TestUser user = registerAndLogin("i18n-csrf");

        user.client().withHeader("Accept-Language", "kk").postWithoutCsrf("/api/organizations", Map.of("name", "Cafe", "type", "CAFE"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"))
                .andExpect(jsonPath("$.detail").value("CSRF токені жоқ немесе қате"))
                .andExpect(header().string("Content-Language", "kk"));
    }

    /** A valid CSRF token: this 403 comes from the permission check. The owner shows the request itself works. */
    @Test
    void memberWithoutThePermission() throws Exception {
        TestUser owner = registerAndLogin("i18n-owner");
        TestUser member = registerAndLogin("i18n-member");
        TestUser other = registerAndLogin("i18n-other");
        UUID orgId = createOrganization(owner, "Org", "CAFE");
        addMember(owner, orgId, member);
        addMember(owner, orgId, other);
        String target = "/api/organizations/" + orgId + "/members/" + membershipIdOf(owner, orgId, other.id());

        member.client().withHeader("Accept-Language", "kk").delete(target)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"))
                .andExpect(jsonPath("$.detail").value("Қол жеткізуге тыйым салынған"));

        owner.client().withHeader("Accept-Language", "kk").delete(target).andExpect(status().isNoContent());
    }

    // ---------------------------------------------------------------- 404

    @Test
    void aForeignObjectLooksLikeAMissingOneInEveryLanguage() throws Exception {
        TestUser owner = registerAndLogin("i18n-org");
        TestUser stranger = registerAndLogin("i18n-stranger");
        UUID orgId = createOrganization(owner, "Private", "CAFE");

        for (String language : new String[] {"ru", "kk"}) {
            ApiClient client = stranger.client().withHeader("Accept-Language", language);
            ResultActions foreign = client.get("/api/organizations/" + orgId);
            ResultActions missing = client.get("/api/organizations/" + UUID.randomUUID());

            foreign.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
            missing.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
            assertThat(JsonPath.<String>read(body(foreign), "$.detail")).isEqualTo(JsonPath.<String>read(body(missing), "$.detail"));
        }
        stranger.client().withHeader("Accept-Language", "ru").get("/api/organizations/" + orgId)
                .andExpect(jsonPath("$.detail").value("Организация не найдена"));
        stranger.client().withHeader("Accept-Language", "kk").get("/api/organizations/" + orgId)
                .andExpect(jsonPath("$.detail").value("Ұйым табылмады"));
        owner.client().get("/api/organizations/" + orgId).andExpect(status().isOk());
    }

    // ---------------------------------------------------------------- 405, 415: Spring's own errors

    @Test
    void errorsSpringProducesAreOursToo() throws Exception {
        TestUser user = registerAndLogin("i18n-mvc");
        ApiClient client = user.client().withHeader("Accept-Language", "kk");

        client.get("/api/auth/register")
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"))
                .andExpect(jsonPath("$.detail").value("Бұл әдіске қолдау көрсетілмейді"))
                .andExpect(header().string("Content-Language", "kk"))
                .andExpect(header().stringValues("Vary", hasItem("Accept-Language")));
        client.postWithContentType("/api/organizations", MediaType.TEXT_PLAIN, "x")
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.detail").value("Бұл мазмұн түріне қолдау көрсетілмейді"));
        client.get("/api/does-not-exist")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Нысан табылмады"));
    }

    // ---------------------------------------------------------------- 409

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "ru | Аккаунт с таким e-mail уже существует",
        "kk | Мұндай e-mail-мен аккаунт бұрыннан бар",
    })
    void emailTaken(String language, String detail) throws Exception {
        TestUser user = registerAndLogin("i18n-taken");

        ResultActions result = newClient().withHeader("Accept-Language", language).post("/api/auth/register",
                Map.of("email", user.email(), "password", PASSWORD, "displayName", "Again"));

        result.andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_TAKEN"))
                .andExpect(jsonPath("$.detail").value(detail));
        assertProblem(result, "title", "status", "detail", "instance", "code");
    }

    // ---------------------------------------------------------------- 410, 422, 429

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "ru | Приглашение истекло или отозвано",
        "kk | Шақырудың мерзімі өтті немесе ол кері қайтарылды",
    })
    void gone(String language, String detail) throws Exception {
        probe(language, "/gone")
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("INVITATION_EXPIRED"))
                .andExpect(jsonPath("$.detail").value(detail))
                .andExpect(header().string("Content-Language", language));
    }

    @Test
    void idempotencyKeyInRussian() throws Exception {
        probe("ru", "/idempotency")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"))
                .andExpect(jsonPath("$.detail").value("Этот Idempotency-Key уже использован с другим запросом"));
    }

    /** A constraint on a parameter of a controller method takes another way through Spring. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "ru | Длина не должна превышать 3",
        "kk | Ұзындығы 3 таңбадан аспауы керек",
    })
    void aConstraintOnAMethodParameter(String language, String message) throws Exception {
        probe(language, "/method-validation?q=long")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("q"))
                .andExpect(jsonPath("$.errors[0].message").value(message))
                .andExpect(header().string("Content-Language", language));
    }

    /** The Kazakh text of a key is answered in Kazakh (the fallback to Russian is covered by ApiMessagesTests). */
    @Test
    void theKazakhIdempotencyTextIsAnsweredInKazakh() throws Exception {
        probe("kk", "/idempotency")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Бұл Idempotency-Key басқа сұрауда бұрын қолданылған"))
                .andExpect(header().string("Content-Language", "kk"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "ru | Слишком много запросов. Повторите позже",
        "kk | Сұраулар тым көп. Кейінірек қайталап көріңіз",
    })
    void rateLimitedKeepsRetryAfter(String language, String detail) throws Exception {
        ResultActions result = probe(language, "/rate-limited");

        result.andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "30"))
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"))
                .andExpect(jsonPath("$.detail").value(detail));
        assertProblem(result, "title", "status", "detail", "instance", "code");
    }

    // ---------------------------------------------------------------- what is not translated

    @Test
    void extraFieldsAndCodesStayAsTheyAre() throws Exception {
        probe("kk", "/extra-fields")
                .andExpect(jsonPath("$.code").value("SOME_CONFLICT"))
                .andExpect(jsonPath("$.attemptsLeft").value(3))
                .andExpect(jsonPath("$.missing[0]").value("BRANCH"))
                .andExpect(jsonPath("$.purchaseId").value("00000000-0000-0000-0000-000000000042"));
    }

    /** SOME_CONFLICT has no text in the bundles: neither the key nor the English message may show. */
    @Test
    void aCodeWithoutATextGetsAGenericTextInstead() throws Exception {
        probe("ru", "/extra-fields")
                .andExpect(jsonPath("$.detail").value("Не удалось выполнить запрос"))
                .andExpect(content().string(not(containsString("Something clashes"))));
        probe("kk", "/extra-fields")
                .andExpect(jsonPath("$.detail").value("Сұрауды орындау мүмкін болмады"));
    }

    // ---------------------------------------------------------------- 500

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "ru | Внутренняя ошибка сервера",
        "kk | Сервердің ішкі қатесі",
    })
    void anUnexpectedErrorExposesNothing(String language, String detail) throws Exception {
        probe(language, "/boom")
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.detail").value(detail))
                .andExpect(content().string(not(containsString("password_hash"))))
                .andExpect(content().string(not(containsString("IllegalState"))));
    }

    // ---------------------------------------------------------------- headers

    @Test
    void headersOfALocalizedError() throws Exception {
        probe("kk", "/rate-limited")
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string("Content-Language", "kk"))
                .andExpect(header().stringValues("Vary", hasItem("Accept-Language")))
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"));
    }

    @Test
    void securityErrorsCarryTheSameHeaders() throws Exception {
        newClient().withHeader("Accept-Language", "kk").get("/api/auth/me")
                .andExpect(header().string("Content-Language", "kk"))
                .andExpect(header().stringValues("Vary", hasItem("Accept-Language")))
                .andExpect(header().string("Cache-Control", containsString("no-store")));
    }

    /** A successful response has no text to translate, so it says nothing about language. */
    @Test
    void successfulResponsesAreNotAffected() throws Exception {
        newClient().withHeader("Accept-Language", "kk").get("/api/auth/csrf")
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Content-Language"));
    }

    @Test
    void cookiesAndSessionsAreNotTouchedByTheLanguage() throws Exception {
        TestUser user = registerAndLogin("i18n-session");
        ApiClient client = user.client().withHeader("Accept-Language", "kk");

        ResultActions result = client.get("/api/auth/me");

        result.andExpect(status().isOk()).andExpect(jsonPath("$.email").value(user.email()));
        assertThat(result.andReturn().getResponse().getHeaders("Set-Cookie")).isEmpty();
    }

    // ---------------------------------------------------------------- helpers

    private ResultActions probe(String language, String path) throws Exception {
        return registerAndLogin("i18n-probe").client().withHeader("Accept-Language", language).get(PROBE + path);
    }

    private void addMember(TestUser owner, UUID orgId, TestUser member) throws Exception {
        owner.client().post("/api/organizations/" + orgId + "/members", Map.of("email", member.email(), "role", "MEMBER"))
                .andExpect(status().isCreated());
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
}
