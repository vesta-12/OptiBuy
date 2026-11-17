package kz.optibuy.routes;

import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.servlet.HandlerMapping;

import java.nio.charset.StandardCharsets;

import kz.optibuy.ApiClient;
import tools.jackson.databind.json.JsonMapper;

/** Real filter chain, sessions and CSRF. It can also tell which route answered. */
public final class MockMvcTransport implements RouteTransport {

    private final MockMvc mockMvc;
    private final JsonMapper json;

    public MockMvcTransport(MockMvc mockMvc, JsonMapper json) {
        this.mockMvc = mockMvc;
        this.json = json;
    }

    @Override
    public Session newSession() {
        ApiClient client = new ApiClient(mockMvc, json);
        return (method, uri, body, csrf, headers) -> {
            try {
                headers.forEach(client::withHeader);
                MvcResult result = switch (csrf) {
                    case VALID -> client.send(method, uri, body).andReturn();
                    case MISSING -> client.sendWithoutCsrf(method, uri, body).andReturn();
                    case WRONG -> client.sendWithCsrfToken(method, uri, body, "not-the-token").andReturn();
                };
                headers.keySet().forEach(client::withoutHeader);
                Object route = result.getRequest().getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
                return new Answer(result.getResponse().getStatus(),
                        result.getResponse().getContentAsString(StandardCharsets.UTF_8), route == null ? null : route.toString());
            } catch (Exception e) {
                throw new IllegalStateException(method + " " + uri + " did not produce a response", e);
            }
        };
    }
}
