package kz.optibuy.shared.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

import kz.optibuy.IntegrationTestSupport;

/**
 * Pins the error responses of real endpoints, through the real security chain, field by field. These
 * tests passed on the code before {@code ApiException} was extended ({@code B0-03}). The only change
 * since then is the language of {@code detail}, which {@code D-17} changes on purpose ({@code B0-04}):
 * statuses, codes and fields are as they were. Every request here is valid (session, CSRF token,
 * existing object), so that a 403 or 404 is about access and nothing else.
 */
class ApiErrorCompatibilityTests extends IntegrationTestSupport {

    // ---------------------------------------------------------------- 400

    @Test
    void validationError() throws Exception {
        ResultActions result = newClient().post("/api/auth/register",
                Map.of("email", "not-an-email", "password", PASSWORD, "displayName", "Name"));

        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.detail").value("Запрос не прошёл проверку"))
                .andExpect(jsonPath("$.title").value("Bad Request"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.instance").value("/api/auth/register"))
                .andExpect(jsonPath("$.errors[0].field").value("email"));
        assertProblem(result, "title", "status", "detail", "instance", "code", "errors");
    }

    @Test
    void malformedBody() throws Exception {
        ResultActions result = newClient().postRaw("/api/auth/register", "{\"email\": ");

        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
        assertProblem(result, "title", "status", "detail", "instance", "code");
    }

    // ---------------------------------------------------------------- 401

    @Test
    void anonymousRequest() throws Exception {
        ResultActions result = newClient().get("/api/auth/me");

        result.andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.detail").value("Требуется вход"));
        assertProblem(result, "title", "status", "detail", "instance", "code");
    }

    @Test
    void wrongPassword() throws Exception {
        TestUser user = registerAndLogin("compat-login");

        ResultActions result = newClient().post("/api/auth/login",
                Map.of("email", user.email(), "password", "wrong password here"));

        result.andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
                .andExpect(jsonPath("$.detail").value("Неверный e-mail или пароль"));
        assertProblem(result, "title", "status", "detail", "instance", "code");
    }

    // ---------------------------------------------------------------- 403

    @Test
    void missingCsrfToken() throws Exception {
        TestUser user = registerAndLogin("compat-csrf");

        ResultActions result = user.client().postWithoutCsrf("/api/organizations",
                Map.of("name", "Cafe", "type", "CAFE"));

        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"))
                .andExpect(jsonPath("$.detail").value("CSRF-токен отсутствует или неверен"));
        assertProblem(result, "title", "status", "detail", "instance", "code");
    }

    @Test
    void invalidCsrfToken() throws Exception {
        TestUser user = registerAndLogin("compat-csrf2");

        user.client().postWithCsrfToken("/api/organizations", Map.of("name", "Cafe", "type", "CAFE"), "wrong")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
    }

    /** With a valid CSRF token: this 403 comes from the permission check, and the owner shows the request works. */
    @Test
    void memberWithoutThePermission() throws Exception {
        TestUser owner = registerAndLogin("compat-owner");
        TestUser member = registerAndLogin("compat-member");
        TestUser other = registerAndLogin("compat-other");
        UUID orgId = createOrganization(owner, "Compat", "CAFE");
        addMember(owner, orgId, member);
        addMember(owner, orgId, other);
        String target = "/api/organizations/" + orgId + "/members/" + membershipIdOf(owner, orgId, other.id());

        ResultActions result = member.client().delete(target);

        result.andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"))
                .andExpect(jsonPath("$.detail").value("Доступ запрещён"));
        assertProblem(result, "title", "status", "detail", "instance", "code");
        owner.client().delete(target).andExpect(status().isNoContent());
    }

    // ---------------------------------------------------------------- 404

    /** An existing object of another organization looks exactly like a missing one. */
    @Test
    void organizationOfSomebodyElse() throws Exception {
        TestUser owner = registerAndLogin("compat-org");
        TestUser stranger = registerAndLogin("compat-stranger");
        UUID orgId = createOrganization(owner, "Private", "CAFE");
        String path = "/api/organizations/" + orgId;

        ResultActions foreign = stranger.client().delete(path + "/members/" + membershipIdOf(owner, orgId, owner.id()));
        ResultActions missing = stranger.client().delete("/api/organizations/" + UUID.randomUUID() + "/members/" + UUID.randomUUID());

        foreign.andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.detail").value("Организация не найдена"));
        assertProblem(foreign, "title", "status", "detail", "instance", "code");
        missing.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        assertThat(JsonPath.<String>read(body(foreign), "$.detail")).isEqualTo(JsonPath.<String>read(body(missing), "$.detail"));
        owner.client().get(path).andExpect(status().isOk());
    }

    // ---------------------------------------------------------------- 409

    @Test
    void emailAlreadyTaken() throws Exception {
        TestUser user = registerAndLogin("compat-taken");

        ResultActions result = newClient().post("/api/auth/register",
                Map.of("email", user.email(), "password", PASSWORD, "displayName", "Again"));

        result.andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_TAKEN"))
                .andExpect(jsonPath("$.detail").value("Аккаунт с таким e-mail уже существует"));
        assertProblem(result, "title", "status", "detail", "instance", "code");
    }

    @Test
    void lastOwner() throws Exception {
        TestUser owner = registerAndLogin("compat-last");
        UUID orgId = createOrganization(owner, "Last", "CAFE");

        ResultActions result = owner.client().delete(
                "/api/organizations/" + orgId + "/members/" + membershipIdOf(owner, orgId, owner.id()));

        result.andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LAST_OWNER"))
                .andExpect(jsonPath("$.detail").value("Нельзя исключить последнего владельца организации"));
        assertProblem(result, "title", "status", "detail", "instance", "code");
    }

    // ---------------------------------------------------------------- helpers

    private void addMember(TestUser owner, UUID orgId, TestUser member) throws Exception {
        owner.client().post("/api/organizations/" + orgId + "/members", Map.of("email", member.email(), "role", "MEMBER"))
                .andExpect(status().isCreated());
    }

    /** The exact set of fields: nothing added, nothing lost, and the error stays problem+json. */
    private static void assertProblem(ResultActions result, String... fields) throws Exception {
        result.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")));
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
