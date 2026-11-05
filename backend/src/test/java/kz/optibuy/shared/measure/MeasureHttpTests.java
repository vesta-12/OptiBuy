package kz.optibuy.shared.measure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import kz.optibuy.ApiClient;
import kz.optibuy.IntegrationTestSupport;
import kz.optibuy.shared.money.Money;
import tools.jackson.databind.json.JsonMapper;

/** The real filter chain and the real JsonMapper of the application, with a controller that exists only here. */
@Import(MeasureHttpTests.Probe.class)
class MeasureHttpTests extends IntegrationTestSupport {

    private static final String URI = "/api/test-measure/echo";

    private static final String VALID = """
            {"need":{"value":"1.5","unit":"L"},\
            "pack":{"kind":"CRATE","innerCount":6,"content":{"value":"1","unit":"L"},"label":null},\
            "price":{"amount":{"amount":"7200.50","currency":"KZT"},"per":"PACK"},\
            "unknownPrice":{"amount":null,"per":"KG"},\
            "coverage":"UNKNOWN",\
            "source":{"kind":"DEMO","label":null,"url":null},\
            "name":{"ru":"Молоко","kk":null},\
            "total":{"amount":"0.00","currency":"KZT"}}""";

    @Autowired
    JsonMapper applicationMapper;

    private ApiClient client() throws Exception {
        return registerAndLogin("measure").client();
    }

    @Test
    void theResponseIsExactlyTheContractsShape() throws Exception {
        String body = client().postRaw(URI, VALID)
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);

        assertThat(body).isEqualTo(VALID);
    }

    @Test
    void theMapperOfTheApplicationWritesTheSameAsAPlainOne() {
        Payload payload = applicationMapper.readValue(VALID, Payload.class);

        assertThat(applicationMapper.writeValueAsString(payload)).isEqualTo(VALID);
        assertThat(JsonMapper.builder().build().writeValueAsString(payload)).isEqualTo(VALID);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{\"need\":{\"value\":1.5,\"unit\":\"L\"}}",
        "{\"need\":{\"value\":\"1E+1000000\",\"unit\":\"L\"}}",
        "{\"need\":{\"value\":\"1\",\"unit\":\"LITRE\"}}",
        "{\"need\":{\"value\":\"1\",\"unit\":0}}",
        "{\"pack\":{\"kind\":\"BOX\",\"innerCount\":6.5,\"content\":{\"value\":\"1\",\"unit\":\"L\"},\"label\":null}}",
        "{\"pack\":{\"kind\":\"BOX\",\"innerCount\":0,\"content\":{\"value\":\"1\",\"unit\":\"L\"},\"label\":null}}",
        "{\"price\":{\"amount\":0,\"per\":\"L\"}}",
        "{\"price\":{\"per\":\"L\"}}",
        "{\"price\":{\"amount\":{\"amount\":-1,\"currency\":\"KZT\"},\"per\":\"L\"}}",
        "{\"total\":{\"amount\":1250.5,\"currency\":\"KZT\"}}",
        "{\"coverage\":\"MAYBE\"}",
        "{\"source\":{\"kind\":\"IMPORT\",\"label\":null,\"url\":\"javascript:alert(1)\"}}",
        "{\"name\":{\"ru\":\"\",\"kk\":null}}",
    })
    void aBadValueIsAClientErrorThatGivesNothingAway(String json) throws Exception {
        client().withHeader("Accept-Language", "ru").postRaw(URI, json)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"))
                .andExpect(content().string(not(containsString("kz.optibuy"))))
                .andExpect(content().string(not(containsString("Exception"))))
                .andExpect(content().string(not(containsString("javascript"))));
    }

    /** A request type of a later task, with every shared value in it. */
    record Payload(Quantity need, PackSpec pack, Price price, Price unknownPrice, Tri coverage, DataSource source,
            LocalizedText name, Money total) {
    }

    @TestConfiguration(proxyBeanMethods = false)
    @Import(ProbeController.class)
    static class Probe {
    }

    @RestController
    @RequestMapping("/api/test-measure")
    static class ProbeController {

        @PostMapping("/echo")
        Payload echo(@RequestBody Payload payload) {
            return payload;
        }
    }
}
