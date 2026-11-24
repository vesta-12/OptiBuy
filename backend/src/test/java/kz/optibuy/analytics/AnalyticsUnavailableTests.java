package kz.optibuy.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import kz.optibuy.IntegrationTestSupport;

/**
 * D-40: without {@code ANALYTICS_SUBJECT_SECRET} the application starts (this class is the proof: its context has none) and the two
 * routes of the pseudonymous analytics answer {@code 503 ANALYTICS_UNAVAILABLE} in the language of the client. Nothing is stored.
 * The rest of the module does not need the secret.
 */
@TestPropertySource(properties = "optibuy.analytics.subject-secret=")
class AnalyticsUnavailableTests extends IntegrationTestSupport {

    private static Map<String, Object> batch() {
        return Map.of("events", List.of(Map.of("name", "PAGE_VIEW", "at", "2026-11-22T10:15:45Z", "page", "/catalog", "role", "CAFE")));
    }

    @Test
    void bothRoutesAnswerServiceUnavailableAndStoreNothing() throws Exception {
        TestUser anna = registerAndLogin("an-503");
        int before = jdbc.queryForObject("select count(*) from analytics_subject", Integer.class);
        int eventsBefore = jdbc.queryForObject("select count(*) from analytics_event", Integer.class);

        anna.client().post("/api/analytics/batch", batch()).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("ANALYTICS_UNAVAILABLE")).andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.detail").value("Сбор статистики сейчас недоступен"));
        anna.client().post("/api/analytics/rating", Map.of("rating", "GOOD", "context", "CHECKOUT")).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("ANALYTICS_UNAVAILABLE"));
        anna.client().withHeader("Accept-Language", "kk").post("/api/analytics/batch", batch()).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail").value("Статистика жинау қазір қолжетімсіз"));

        assertThat(jdbc.queryForObject("select count(*) from analytics_subject", Integer.class)).isEqualTo(before);
        assertThat(jdbc.queryForObject("select count(*) from analytics_event", Integer.class)).isEqualTo(eventsBefore);
    }

    @Test
    void theStatisticsOfOrganizationsDoNotNeedTheSecret() throws Exception {
        TestUser owner = registerAndLogin("an-503-cafe");
        java.util.UUID org = createOrganization(owner, "Кафе", "CAFE");

        owner.client().get("/api/organizations/" + org + "/insights").andExpect(status().isOk());
    }
}
