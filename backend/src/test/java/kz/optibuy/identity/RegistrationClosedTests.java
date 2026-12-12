package kz.optibuy.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import kz.optibuy.ApiClient;
import kz.optibuy.IntegrationTestSupport;
import kz.optibuy.identity.service.AccountService;

/** D-42: the production default. The shared test context opens registration, so this class has a context of its own. */
@TestPropertySource(properties = {"optibuy.registration.open=false", "optibuy.rate-limit.policies.applications-email.limit=2"})
class RegistrationClosedTests extends IntegrationTestSupport {

    @Autowired
    AccountService accounts;

    @Test
    void registrationAndOrganizationCreationAreClosed() throws Exception {
        newClient().post("/api/auth/register", Map.of("email", uniqueEmail("closed"), "password", PASSWORD, "displayName", "Closed"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("REGISTRATION_CLOSED"));

        String email = uniqueEmail("existing");
        accounts.register(email, PASSWORD, "Existing");
        ApiClient client = newClient();
        client.post("/api/auth/login", Map.of("email", email, "password", PASSWORD)).andExpect(status().isOk());
        client.post("/api/organizations", Map.of("name", "Closed org", "type", "CAFE"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("REGISTRATION_CLOSED"));
        assertThat(jdbc.queryForObject("select count(*) from user_account where email = ?", Long.class, email)).isEqualTo(1L);
    }

    @Test
    void theFormIsLimitedPerEmailAndTheLimitIsCountedWhateverTheAnswer() throws Exception {
        String email = uniqueEmail("limited");
        Map<String, Object> form = Map.of("phone", "+77011112233", "email", email, "organizationName", "X", "clientType", "CAFE");

        newClient().post("/api/public/applications", form).andExpect(status().isAccepted());
        newClient().post("/api/public/applications", form).andExpect(status().isAccepted());
        newClient().post("/api/public/applications", form).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"));
        assertThat(jdbc.queryForObject("select count(*) from registration_application where email = ?", Long.class, email)).isEqualTo(1L);
    }
}
