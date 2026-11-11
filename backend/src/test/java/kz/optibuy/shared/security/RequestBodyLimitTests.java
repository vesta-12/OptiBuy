package kz.optibuy.shared.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;

import com.jayway.jsonpath.JsonPath;

import kz.optibuy.IntegrationTestSupport;

/**
 * The body limit of 1 MB (D-22) on the real filter chain. Bodies without {@code Content-Length} (chunked) are in
 * {@code RateLimitRealHttpTests}: MockMvc always knows the length.
 */
class RequestBodyLimitTests extends IntegrationTestSupport {

    private static final int LIMIT = 1024 * 1024;

    private static byte[] jsonOfSize(int size) {
        // {"email":"aaa…","password":"x"} padded to the exact size
        String head = "{\"email\":\"";
        String tail = "\",\"password\":\"x\"}";
        char[] padding = new char[size - head.length() - tail.length()];
        Arrays.fill(padding, 'a');
        return (head + new String(padding) + tail).getBytes(StandardCharsets.UTF_8);
    }

    private MockHttpServletResponse login(byte[] body, String language) throws Exception {
        return mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body)
                .header("Accept-Language", language)).andReturn().getResponse();
    }

    @Test
    void aBodyOverTheLimitIsRefusedWith413BeforeSecurity() throws Exception {
        MockHttpServletResponse response = login(jsonOfSize(LIMIT + 1), "ru");
        assertThat(response.getStatus()).isEqualTo(413);
        assertThat(response.getContentType()).startsWith("application/problem+json");
        String body = response.getContentAsString(StandardCharsets.UTF_8);
        assertThat((String) JsonPath.read(body, "$.code")).isEqualTo("PAYLOAD_TOO_LARGE");
        assertThat((String) JsonPath.read(body, "$.detail")).isEqualTo("Размер запроса превышает допустимый");
        assertThat(response.getHeader("Content-Language")).isEqualTo("ru");
        assertThat(response.getHeader("Connection")).isEqualTo("close");
        assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
        assertThat(response.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        // no CSRF token was sent: the refusal came before Spring Security even looked
    }

    @Test
    void inKazakh() throws Exception {
        MockHttpServletResponse response = login(jsonOfSize(LIMIT + 1), "kk");
        assertThat(response.getStatus()).isEqualTo(413);
        assertThat((String) JsonPath.read(response.getContentAsString(StandardCharsets.UTF_8), "$.detail"))
                .isEqualTo("Сұрау өлшемі рұқсат етілгеннен асып кетті");
    }

    @Test
    void aBodyOfExactlyTheLimitGoesOnToTheUsualChecks() throws Exception {
        // no CSRF token: past the limit filter, Spring Security refuses it as usual
        MockHttpServletResponse response = login(jsonOfSize(LIMIT), "ru");
        assertThat(response.getStatus()).isEqualTo(403);
        assertThat((String) JsonPath.read(response.getContentAsString(), "$.code")).isEqualTo("CSRF_INVALID");
    }

    @Test
    void anyMethodAndPathIsBounded() throws Exception {
        assertThat(mockMvc.perform(post("/api/nowhere").contentType(MediaType.TEXT_PLAIN).content(new byte[LIMIT + 1]))
                .andReturn().getResponse().getStatus()).isEqualTo(413);
        assertThat(mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/auth/me")
                .content(new byte[LIMIT + 1])).andReturn().getResponse().getStatus()).isEqualTo(413);
    }

    /** Uploads get their own limits with the files (B0-11); this filter lets them through to security. */
    @Test
    void multipartIsLeftToTheUploadLimits() throws Exception {
        MockHttpServletResponse response = mockMvc.perform(post("/api/auth/login")
                .contentType("multipart/form-data; boundary=x").content(new byte[LIMIT + 1])).andReturn().getResponse();
        assertThat(response.getStatus()).isEqualTo(403);
    }

    @Test
    void aNormalLoginStillWorks() throws Exception {
        TestUser user = registerAndLogin("body-limit");
        assertThat(user.client().get("/api/auth/me").andReturn().getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void theLimitIsValidated() {
        ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(Bind.class);
        runner.withPropertyValues("optibuy.security.max-body-size=0").run(context -> assertThat(context).hasFailed());
        runner.withPropertyValues("optibuy.security.max-body-size=101MB").run(context -> assertThat(context).hasFailed());
        runner.run(context -> assertThat(context.getBean(SecurityProperties.class).maxBodySize().toBytes()).isEqualTo(LIMIT));
        assertThatThrownBy(() -> new RequestBodyLimitFilter(0, null)).isInstanceOf(IllegalArgumentException.class);
    }

    /** Not a {@code @Configuration}: a nested one would replace the application context of this test. */
    @EnableConfigurationProperties(SecurityProperties.class)
    static class Bind {
    }
}
