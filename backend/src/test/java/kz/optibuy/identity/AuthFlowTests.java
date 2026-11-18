package kz.optibuy.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import jakarta.servlet.http.Cookie;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;

import kz.optibuy.ApiClient;
import kz.optibuy.IntegrationTestSupport;

class AuthFlowTests extends IntegrationTestSupport {

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void registerLoginAndMe() throws Exception {
        ApiClient client = newClient();
        String email = uniqueEmail("flow");

        ResultActions registered = client.post("/api/auth/register",
                Map.of("email", email, "password", PASSWORD, "displayName", "Flow User"));
        registered.andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.displayName").value("Flow User"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
        String userId = JsonPath.read(body(registered), "$.id");

        // registering does not log in
        client.get("/api/auth/me").andExpect(status().isUnauthorized());

        client.post("/api/auth/login", Map.of("email", email, "password", PASSWORD))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(userId))
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.memberships").isEmpty())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        client.get("/api/auth/me")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(userId))
                .andExpect(jsonPath("$.displayName").value("Flow User"))
                .andExpect(jsonPath("$.memberships").isEmpty());
    }

    @Test
    void meListsMembershipsWithRole() throws Exception {
        TestUser user = registerAndLogin("me");
        UUID organizationId = createOrganization(user, "Cafe Aroma", "CAFE");

        user.client().get("/api/auth/me")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.memberships.length()").value(1))
                .andExpect(jsonPath("$.memberships[0].organizationId").value(organizationId.toString()))
                .andExpect(jsonPath("$.memberships[0].organizationType").value("CAFE"))
                .andExpect(jsonPath("$.memberships[0].organizationName").value("Cafe Aroma"))
                .andExpect(jsonPath("$.memberships[0].membershipId").isNotEmpty())
                .andExpect(jsonPath("$.memberships[0].permissions").value(org.hamcrest.Matchers.hasItems("ORGANIZATION_READ", "BRANCHES_MANAGE", "CATALOG_READ", "PURCHASES_EDIT")))
                .andExpect(jsonPath("$.memberships[0].permissions").value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem("CATALOG_MANAGE"))))
                .andExpect(jsonPath("$.memberships[0].role").value("OWNER"));
    }

    @Test
    void emailIsTrimmedAndCaseInsensitive() throws Exception {
        ApiClient client = newClient();
        String email = uniqueEmail("case");
        String shouting = "  " + email.toUpperCase(Locale.ROOT) + "  ";

        client.post("/api/auth/register", Map.of("email", shouting, "password", PASSWORD, "displayName", "Case"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(email));

        client.post("/api/auth/login", Map.of("email", email.toUpperCase(Locale.ROOT), "password", PASSWORD))
                .andExpect(status().isOk());

        newClient().post("/api/auth/register", Map.of("email", email, "password", PASSWORD, "displayName", "Again"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_TAKEN"));
    }

    @Test
    void duplicateEmailIsConflict() throws Exception {
        TestUser existing = registerAndLogin("dup");

        newClient().post("/api/auth/register",
                        Map.of("email", existing.email(), "password", PASSWORD, "displayName", "Other"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("EMAIL_TAKEN"))
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    void wrongPasswordAndUnknownEmailGiveTheSameResponse() throws Exception {
        TestUser user = registerAndLogin("creds");

        ResultActions wrongPassword = newClient().post("/api/auth/login",
                Map.of("email", user.email(), "password", "definitely not the password"));
        ResultActions unknownEmail = newClient().post("/api/auth/login",
                Map.of("email", uniqueEmail("ghost"), "password", "definitely not the password"));

        wrongPassword.andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        unknownEmail.andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        assertThat(bodyWithoutRequestId(unknownEmail)).isEqualTo(bodyWithoutRequestId(wrongPassword));
        assertThat(unknownEmail.andReturn().getResponse().getHeaderNames())
                .isEqualTo(wrongPassword.andReturn().getResponse().getHeaderNames());
        assertThat(ApiClient.sessionSetCookies(wrongPassword)).isEmpty();
    }

    @Test
    void anonymousRequestsAreRejectedWithProblemJson() throws Exception {
        newClient().get("/api/organizations")
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.instance").value("/api/organizations"));
        newClient().get("/api/auth/me").andExpect(status().isUnauthorized());
    }

    @Test
    void anonymousRejectionDoesNotCreateASession() throws Exception {
        ResultActions rejected = newClient().get("/api/organizations");

        rejected.andExpect(status().isUnauthorized());
        assertThat(ApiClient.sessionSetCookies(rejected)).isEmpty();
    }

    @Test
    void everythingOutsideTheApiIsDenied() throws Exception {
        TestUser user = registerAndLogin("deny");

        newClient().get("/anything").andExpect(status().isUnauthorized());
        user.client().get("/anything")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        user.client().get("/actuator/health").andExpect(status().isForbidden());
        user.client().get("/api/no-such-endpoint")
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void stateChangingRequestWithoutCsrfTokenIsRejected() throws Exception {
        TestUser user = registerAndLogin("csrf");

        // no token at all (login/register are protected too)
        newClient().postWithoutCsrf("/api/auth/login", Map.of("email", user.email(), "password", PASSWORD))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
        newClient().postWithoutCsrf("/api/auth/register",
                        Map.of("email", uniqueEmail("x"), "password", PASSWORD, "displayName", "X"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));

        // logged in with a valid session, but no token
        user.client().postWithoutCsrf("/api/organizations", Map.of("name", "No CSRF", "type", "CAFE"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));

        // a token that does not match the cookie
        user.client().postWithCsrfToken("/api/organizations", Map.of("name", "Wrong CSRF", "type", "CAFE"),
                        "not-the-token")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));

        // none of the rejected requests created an organization
        user.client().get("/api/organizations").andExpect(jsonPath("$.totalElements").value(0));

        newClient().postWithoutCsrf("/api/auth/logout", null)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
    }

    @Test
    void csrfEndpointReturnsTheTokenOfTheCookie() throws Exception {
        ApiClient client = newClient();

        ResultActions csrf = client.get("/api/auth/csrf");

        csrf.andExpect(status().isOk())
                .andExpect(jsonPath("$.headerName").value("X-XSRF-TOKEN"))
                .andExpect(jsonPath("$.parameterName").value("_csrf"))
                .andExpect(jsonPath("$.token").isNotEmpty());
        String token = JsonPath.read(body(csrf), "$.token");
        assertThat(client.cookie(ApiClient.CSRF_COOKIE)).isEqualTo(token);
        assertThat(ApiClient.setCookies(csrf, ApiClient.CSRF_COOKIE)).hasSize(1);

        // the same token works as header in a state-changing request
        client.postWithCsrfToken("/api/auth/login", Map.of("email", "nobody@example.com", "password", "x"), token)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));

        // while a session cookie is not created for anonymous callers
        assertThat(client.sessionCookie()).isNull();
    }

    @Test
    void csrfCookieIsReadableByScriptAndRestrictedToSameSiteRequests() throws Exception {
        TestUser user = registerAndLogin("cookies");
        ApiClient client = newClient();

        ResultActions csrf = client.get("/api/auth/csrf");
        ResultActions login = client.post("/api/auth/login", Map.of("email", user.email(), "password", PASSWORD));

        for (ResultActions response : List.of(csrf, login)) {
            Cookie cookie = response.andReturn().getResponse().getCookie(ApiClient.CSRF_COOKIE);
            assertThat(cookie).isNotNull();
            assertThat(cookie.isHttpOnly()).as("the SPA must be able to read it").isFalse();
            assertThat(cookie.getSecure()).isTrue();
            assertThat(cookie.getAttribute("SameSite")).isEqualTo("Lax");
            assertThat(cookie.getPath()).isEqualTo("/");
        }
    }

    @Test
    void loginChangesTheSessionIdAndTheCsrfToken() throws Exception {
        TestUser user = registerAndLogin("fixation");
        ApiClient client = user.client();
        String sessionBefore = client.sessionCookie();
        String csrfBefore = client.cookie(ApiClient.CSRF_COOKIE);
        assertThat(sessionBefore).isNotBlank();
        assertThat(csrfBefore).isNotBlank();
        ApiClient attacker = client.copyOfSession();

        client.post("/api/auth/login", Map.of("email", user.email(), "password", PASSWORD))
                .andExpect(status().isOk());

        assertThat(client.sessionCookie()).isNotBlank().isNotEqualTo(sessionBefore);
        assertThat(client.cookie(ApiClient.CSRF_COOKIE)).isNotBlank().isNotEqualTo(csrfBefore);
        client.get("/api/auth/me").andExpect(status().isOk());
        // the old session id is dead
        attacker.get("/api/auth/me").andExpect(status().isUnauthorized());
    }

    @Test
    void logoutInvalidatesTheSession() throws Exception {
        TestUser user = registerAndLogin("logout");
        ApiClient client = user.client();
        ApiClient oldSession = client.copyOfSession();
        client.get("/api/auth/me").andExpect(status().isOk());

        ResultActions logout = client.post("/api/auth/logout", null);

        logout.andExpect(status().isNoContent());
        assertThat(ApiClient.sessionSetCookies(logout)).isNotEmpty()
                .allSatisfy(header -> assertThat(header.toLowerCase(Locale.ROOT)).contains("max-age=0"));
        assertThat(client.sessionCookie()).isNull();
        client.get("/api/auth/me").andExpect(status().isUnauthorized());
        oldSession.get("/api/auth/me")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        oldSession.get("/api/organizations").andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("select count(*) from spring_session where principal_name = ?",
                Integer.class, user.id().toString())).isZero();
    }

    @Test
    void logoutWithoutSessionIsHarmless() throws Exception {
        newClient().post("/api/auth/logout", null).andExpect(status().isNoContent());
    }

    @Test
    void logoutIsPostOnly() throws Exception {
        TestUser user = registerAndLogin("logoutget");

        user.client().get("/api/auth/logout").andExpect(status().is4xxClientError());

        user.client().get("/api/auth/me").andExpect(status().isOk());
    }

    @Test
    void sessionIsStoredInPostgresWithoutThePasswordHash() throws Exception {
        TestUser user = registerAndLogin("store");

        Map<String, Object> session = jdbc.queryForMap(
                "select primary_id, max_inactive_interval from spring_session where principal_name = ?",
                user.id().toString());
        assertThat(((Number) session.get("max_inactive_interval")).intValue()).isEqualTo(12 * 60 * 60);

        List<byte[]> attributes = jdbc.queryForList(
                "select attribute_bytes from spring_session_attributes where session_primary_id = ?",
                byte[].class, session.get("primary_id"));
        assertThat(attributes).isNotEmpty();
        for (byte[] bytes : attributes) {
            String text = new String(bytes, StandardCharsets.ISO_8859_1);
            assertThat(text).doesNotContain("bcrypt", "$2a$", "$2b$", PASSWORD);
        }
        // the principal name of the session is the user id, not the e-mail
        assertThat(user.id().toString()).hasSizeLessThanOrEqualTo(100);
    }

    @Test
    void passwordMustHaveTwelveCharactersAndFitBcrypt() throws Exception {
        ApiClient client = newClient();

        register(client, "x".repeat(11)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("password"));
        register(client, "x".repeat(12)).andExpect(status().isCreated());
        register(client, "y".repeat(72)).andExpect(status().isCreated());
        // bcrypt reads 72 bytes only: longer input is refused instead of failing or being cut silently
        register(client, "z".repeat(73)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("password"));
        register(client, "я".repeat(36)).andExpect(status().isCreated()); // 72 bytes
        register(client, "я".repeat(37)).andExpect(status().isBadRequest()); // 74 bytes
    }

    @Test
    void passwordWithNonAsciiCharactersWorks() throws Exception {
        ApiClient client = newClient();
        String email = uniqueEmail("cyr");
        String password = "Пароль-Пароль-Пароль-Пароль-Пароль-12"; // 36 characters, 66 bytes

        client.post("/api/auth/register", Map.of("email", email, "password", password, "displayName", "Cyr"))
                .andExpect(status().isCreated());

        client.post("/api/auth/login", Map.of("email", email, "password", password)).andExpect(status().isOk());
        newClient().post("/api/auth/login", Map.of("email", email, "password", password.substring(1)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void tooLongLoginPasswordIsRejectedWithoutReachingBcrypt() throws Exception {
        newClient().post("/api/auth/login", Map.of("email", "someone@example.com", "password", "p".repeat(500)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("password"));
    }

    @Test
    void loginRequestIsValidated() throws Exception {
        newClient().post("/api/auth/login", Map.of("email", "", "password", ""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors.length()").value(2));
    }

    @Test
    void errorsAreProblemJsonEvenWhenTheClientAsksForPlainJson() throws Exception {
        newClient().get("/api/organizations")
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(content().string(not(containsString("Exception"))));
    }

    private ResultActions register(ApiClient client, String password) throws Exception {
        return client.post("/api/auth/register",
                Map.of("email", uniqueEmail("pw"), "password", password, "displayName", "Pw"));
    }
}
