package kz.optibuy;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;

/** Without CORS_ALLOWED_ORIGINS no origin is allowed: no response carries Access-Control-* headers. */
class CorsDisabledByDefaultTests extends IntegrationTestSupport {

    @Test
    void preflightFromAnyOriginGetsNoCorsHeaders() throws Exception {
        mockMvc.perform(options("/api/organizations")
                        .header("Origin", "https://evil.example")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "content-type,x-xsrf-token"))
                // Spring ends a preflight itself; without an Access-Control-Allow-Origin the browser blocks the call
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Methods"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Headers"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Credentials"));
    }

    @Test
    void simpleCrossOriginRequestGetsNoCorsHeaders() throws Exception {
        mockMvc.perform(get("/api/auth/csrf").header("Origin", "https://evil.example"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }
}
