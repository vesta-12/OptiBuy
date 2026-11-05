package kz.optibuy.shared.i18n;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

import kz.optibuy.IntegrationTestSupport;

/**
 * The profile step inside the real application, in the DispatcherServlet and in the security chain.
 * The provider here is a test stand-in: accounts have no saved language until {@code B1-02}. So this
 * shows that the step is wired correctly and in the right order, not that a saved language works.
 */
@Import(ProfileLocaleStepTests.StandIn.class)
class ProfileLocaleStepTests extends IntegrationTestSupport {

    @TestConfiguration(proxyBeanMethods = false)
    static class StandIn {

        @Bean
        ProfileLocaleProvider profileIsKazakh() {
            return () -> Optional.of(ApiLanguages.KK);
        }
    }

    @Test
    void withoutAHeaderTheProfileDecides() throws Exception {
        newClient().get("/api/auth/me")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Жүйеге кіру қажет"));
    }

    @Test
    void anUnsupportedLanguageFallsBackToTheProfile() throws Exception {
        newClient().withHeader("Accept-Language", "en").post("/api/auth/login", Map.of("email", "a@example.com", "password", "wrong password here"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("E-mail немесе құпиясөз қате"))
                .andExpect(header().string("Content-Language", "kk"));
    }

    @Test
    void aSupportedHeaderBeatsTheProfile() throws Exception {
        newClient().withHeader("Accept-Language", "ru").get("/api/auth/me")
                .andExpect(jsonPath("$.detail").value("Требуется вход"));
    }
}
