package kz.optibuy.identity;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;

import kz.optibuy.IntegrationTestSupport;

class ValidationAndPaginationTests extends IntegrationTestSupport {

    @Test
    void invalidBodyGivesValidationFailedWithFieldErrors() throws Exception {
        TestUser user = registerAndLogin("val");

        user.client().post("/api/organizations", Map.of("name", "   ", "type", "CAFE"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value("name"))
                .andExpect(jsonPath("$.errors[0].message").isNotEmpty());

        user.client().post("/api/organizations", Map.of("name", "x".repeat(201)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[?(@.field=='name')]").isNotEmpty())
                .andExpect(jsonPath("$.errors[?(@.field=='type')]").isNotEmpty());
    }

    @Test
    void registrationReportsEveryInvalidField() throws Exception {
        newClient().post("/api/auth/register", Map.of("email", "not-an-email", "password", "short", "displayName", ""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[?(@.field=='email')]").isNotEmpty())
                .andExpect(jsonPath("$.errors[?(@.field=='password')]").isNotEmpty())
                .andExpect(jsonPath("$.errors[?(@.field=='displayName')]").isNotEmpty())
                .andExpect(content().string(not(containsString("short"))));
    }

    @Test
    void malformedJsonGivesMalformedRequest() throws Exception {
        TestUser user = registerAndLogin("json");

        user.client().postRaw("/api/organizations", "{\"name\": \"Broken\", ")
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"))
                .andExpect(content().string(not(containsString("Jackson"))))
                .andExpect(content().string(not(containsString("kz.optibuy"))));
        user.client().postRaw("/api/organizations", "")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
        user.client().post("/api/organizations", Map.of("name", "Bad type", "type", "BAKERY"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    @Test
    void invalidIdInThePathIsABadRequestNotAServerError() throws Exception {
        TestUser user = registerAndLogin("uuid");

        user.client().get("/api/organizations/not-a-uuid")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("organizationId"));
    }

    @Test
    void unsupportedMethodAndMediaTypeUseTheSameFormat() throws Exception {
        TestUser user = registerAndLogin("verbs");

        user.client().send(HttpMethod.DELETE, "/api/organizations", null)
                .andExpect(status().isMethodNotAllowed())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
        user.client().get("/api/auth/me").andExpect(status().isOk());

        user.client().postWithContentType("/api/organizations", MediaType.TEXT_PLAIN, "name=x")
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
    }

    @Test
    void pageSizeDefaultsToTwentyAndIsCappedAtOneHundred() throws Exception {
        TestUser user = registerAndLogin("size");

        user.client().get("/api/organizations")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.page").value(0));
        user.client().get("/api/organizations?size=1000")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(100));
        user.client().get("/api/organizations?size=100")
                .andExpect(jsonPath("$.size").value(100));
        user.client().get("/api/organizations?size=7")
                .andExpect(jsonPath("$.size").value(7));
    }

    @Test
    void pagingAndSortingWork() throws Exception {
        TestUser user = registerAndLogin("paging");
        for (String name : new String[] {"Bravo", "Alpha", "Charlie"}) {
            createOrganization(user, name, "CAFE");
        }

        user.client().get("/api/organizations?size=2&page=0")
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].name").value("Alpha"))
                .andExpect(jsonPath("$.items[1].name").value("Bravo"))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2));
        user.client().get("/api/organizations?size=2&page=1")
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].name").value("Charlie"));
        user.client().get("/api/organizations?sort=name,desc")
                .andExpect(jsonPath("$.items[0].name").value("Charlie"))
                .andExpect(jsonPath("$.items[2].name").value("Alpha"));
        user.client().get("/api/organizations?page=5")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.totalElements").value(3));
    }

    @Test
    void unknownSortPropertyIsABadRequest() throws Exception {
        TestUser user = registerAndLogin("sort");
        UUID orgId = createOrganization(user, "Sorted", "CAFE");

        user.client().get("/api/organizations?sort=doesNotExist")
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INVALID_SORT"));
        user.client().get("/api/organizations?sort=organization.version")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_SORT"));
        user.client().get("/api/organizations/" + orgId + "/members?sort=user.passwordHash,desc")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_SORT"))
                .andExpect(content().string(not(containsString("OrganizationMembership"))));
    }

    @Test
    void sortValidationDoesNotLeakForeignOrganizations() throws Exception {
        TestUser owner = registerAndLogin("sleak-o");
        TestUser stranger = registerAndLogin("sleak-s");
        UUID orgId = createOrganization(owner, "Hidden", "CAFE");

        // access is checked before the request is interpreted
        stranger.client().get("/api/organizations/" + orgId + "/members?sort=nonsense")
                .andExpect(status().isNotFound());
    }
}
