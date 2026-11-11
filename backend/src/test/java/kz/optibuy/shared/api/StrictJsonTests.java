package kz.optibuy.shared.api;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import kz.optibuy.IntegrationTestSupport;

/** The mapper of the application on real routes: a wrong JSON type is a malformed body, as the contract says. */
class StrictJsonTests extends IntegrationTestSupport {

    private TestUser owner;
    private UUID organization;

    @BeforeEach
    void setUp() throws Exception {
        owner = registerAndLogin("strict-json");
        organization = createOrganization(owner, "Strict", "CAFE");
    }

    private void malformed(String uri, String json) throws Exception {
        owner.client().postRaw(uri, json).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    /** {@code 0} would be the first constant, and which role that is changes when the list does. */
    @ParameterizedTest
    @ValueSource(strings = {"0", "1", "\"0\"", "\"owner\"", "\"NOT_A_ROLE\"", "true", "1.5", "[]", "{}"})
    void aRoleIsItsCode(String role) throws Exception {
        TestUser target = registerAndLogin("strict-target");

        malformed("/api/organizations/" + organization + "/members", "{\"email\":\"" + target.email() + "\",\"role\":" + role + "}");
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "\"0\"", "\"cafe\"", "true"})
    void aTypeIsItsCode(String type) throws Exception {
        malformed("/api/organizations", "{\"name\":\"X\",\"type\":" + type + "}");
    }

    @ParameterizedTest
    @ValueSource(strings = {"5", "1.5", "true", "[\"a\"]", "{}"})
    void aNameIsText(String name) throws Exception {
        malformed("/api/organizations", "{\"name\":" + name + ",\"type\":\"CAFE\"}");
    }

    @Test
    void aPasswordIsText() throws Exception {
        newClient().postRaw("/api/auth/register", "{\"email\":\"" + uniqueEmail("strict") + "\",\"password\":123456789012,\"displayName\":\"X\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    @Test
    void theRightTypesStillWork() throws Exception {
        owner.client().postRaw("/api/organizations", "{\"name\":\"Fine\",\"type\":\"SUPPLIER\"}").andExpect(status().isCreated());
    }
}
