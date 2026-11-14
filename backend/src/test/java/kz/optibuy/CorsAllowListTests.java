package kz.optibuy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Locale;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

/** CORS_ALLOWED_ORIGINS is an exact allow-list; credentials are allowed, methods and headers are limited. */
@TestPropertySource(properties = "optibuy.security.cors-allowed-origins=https://app.optibuy.test, https://admin.optibuy.test")
class CorsAllowListTests extends IntegrationTestSupport {

    @Test
    void preflightFromAnAllowedOriginIsAnswered() throws Exception {
        mockMvc.perform(options("/api/organizations")
                        .header("Origin", "https://app.optibuy.test")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "content-type,x-xsrf-token,idempotency-key"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://app.optibuy.test"))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"))
                // Spring echoes the requested header names, so the case follows the request
                .andExpect(result -> assertThat(result.getResponse().getHeader("Access-Control-Allow-Headers")
                        .toLowerCase(Locale.ROOT)).contains("content-type", "x-xsrf-token", "idempotency-key"))
                .andExpect(header().string("Access-Control-Allow-Methods", containsString("PATCH")))
                .andExpect(header().string("Access-Control-Allow-Methods", not(containsString("OPTIONS"))))
                .andExpect(header().string("Access-Control-Max-Age", "3600"));
    }

    /** The rejection comes from the CORS filter, and adding to Vary must not lose what CORS put there. */
    @Test
    void aRejectedOriginIsAnsweredInTheLanguageOfTheRequest() throws Exception {
        mockMvc.perform(get("/api/auth/csrf").header("Origin", "https://evil.test").header("Accept-Language", "kk"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"))
                .andExpect(jsonPath("$.detail").value("Бұл мекенжайдан сұрау жіберуге рұқсат жоқ"))
                .andExpect(header().string("Content-Language", "kk"))
                .andExpect(header().stringValues("Vary", org.hamcrest.Matchers.hasItems("Origin", "Accept-Language")));
    }

    /** An error of the security filters and one of the advice write their headers differently. Both must keep Vary. */
    @Test
    void anErrorForAnAllowedOriginKeepsBothVaryValues() throws Exception {
        mockMvc.perform(get("/api/auth/me").header("Origin", "https://app.optibuy.test").header("Accept-Language", "kk"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://app.optibuy.test"))
                .andExpect(header().string("Content-Language", "kk"))
                .andExpect(header().stringValues("Vary", org.hamcrest.Matchers.hasItems("Origin", "Accept-Language")));

        registerAndLogin("cors-vary").client().withHeader("Origin", "https://app.optibuy.test").withHeader("Accept-Language", "kk")
                .get("/api/does-not-exist")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(header().string("Access-Control-Allow-Origin", "https://app.optibuy.test"))
                .andExpect(header().string("Content-Language", "kk"))
                .andExpect(header().stringValues("Vary", org.hamcrest.Matchers.hasItems("Origin", "Accept-Language")));
    }

    @Test
    void secondAllowedOriginWorksToo() throws Exception {
        mockMvc.perform(get("/api/auth/csrf").header("Origin", "https://admin.optibuy.test"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://admin.optibuy.test"))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"))
                .andExpect(header().string("Access-Control-Expose-Headers", "Retry-After, X-Request-Id"));
    }

    @Test
    void otherOriginsAreRejectedInTheUnifiedFormat() throws Exception {
        mockMvc.perform(options("/api/organizations")
                        .header("Origin", "https://evil.example")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
        mockMvc.perform(get("/api/auth/csrf").header("Origin", "https://app.optibuy.test.evil.example"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void headersAndMethodsOutsideTheListAreRejected() throws Exception {
        mockMvc.perform(options("/api/organizations")
                        .header("Origin", "https://app.optibuy.test")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "authorization"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
        mockMvc.perform(options("/api/organizations")
                        .header("Origin", "https://app.optibuy.test")
                        .header("Access-Control-Request-Method", "TRACE"))
                .andExpect(status().isForbidden());
    }

    @Test
    void sameOriginRequestsAreNotAffected() throws Exception {
        mockMvc.perform(get("/api/auth/csrf")).andExpect(status().isOk())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }
}
