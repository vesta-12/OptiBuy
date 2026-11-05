package kz.optibuy.shared.measure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
            "total":{"amount":"0.00","currency":"KZT"},\
            "items":[{"quantity":{"value":"0.000001","unit":"ML"}}]}""";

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

    /** The contract: a wrong type or enum value is a malformed body. */
    @ParameterizedTest
    @ValueSource(strings = {
        "{\"need\":{\"value\":1.5,\"unit\":\"L\"}}",
        "{\"need\":{\"value\":true,\"unit\":\"L\"}}",
        "{\"need\":{\"value\":\"1\",\"unit\":\"LITRE\"}}",
        "{\"need\":{\"value\":\"1\",\"unit\":0}}",
        "{\"pack\":{\"kind\":\"BOX\",\"innerCount\":6.5,\"content\":{\"value\":\"1\",\"unit\":\"L\"},\"label\":null}}",
        "{\"pack\":{\"kind\":\"BOX\",\"innerCount\":\"6\",\"content\":{\"value\":\"1\",\"unit\":\"L\"},\"label\":null}}",
        "{\"price\":{\"amount\":0,\"per\":\"L\"}}",
        "{\"price\":{\"per\":\"L\"}}",
        "{\"total\":{\"amount\":1250.5,\"currency\":\"KZT\"}}",
        "{\"coverage\":\"MAYBE\"}",
    })
    void theWrongTypeIsAMalformedBody(String json) throws Exception {
        client().postRaw(URI, json)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"))
                .andExpect(jsonPath("$.errors").doesNotExist())
                .andExpect(content().string(not(containsString("kz.optibuy"))))
                .andExpect(content().string(not(containsString("Exception"))));
    }

    /** The contract: a value that does not pass is a field error, with the path of the field. */
    @ParameterizedTest(name = "{1}")
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
        "{\"need\":{\"value\":\"abc\",\"unit\":\"L\"}}                    | need.value",
        "{\"need\":{\"value\":\"1E+1000000\",\"unit\":\"L\"}}             | need.value",
        "{\"need\":{\"value\":\"0.0000001\",\"unit\":\"L\"}}              | need.value",
        "{\"need\":{\"value\":null,\"unit\":\"L\"}}                         | need.value",
        "{\"need\":{\"value\":\"1\",\"unit\":null}}                         | need.unit",
        "{\"items\":[{\"quantity\":{\"value\":\"1\",\"unit\":\"L\"}},{\"quantity\":{\"value\":\"abc\",\"unit\":\"L\"}}]} | items[1].quantity.value",
        "{\"pack\":{\"kind\":\"BOX\",\"innerCount\":0,\"content\":{\"value\":\"1\",\"unit\":\"L\"},\"label\":null}} | pack.innerCount",
        "{\"pack\":{\"kind\":\"BOX\",\"content\":{\"value\":\"1\",\"unit\":\"L\"},\"label\":null}} | pack.innerCount",
        "{\"pack\":{\"kind\":\"BOX\",\"innerCount\":99999999999,\"content\":{\"value\":\"1\",\"unit\":\"L\"},\"label\":null}} | pack.innerCount",
        "{\"pack\":{\"kind\":\"BOX\",\"innerCount\":2,\"content\":{\"value\":\"999999999999\",\"unit\":\"L\"},\"label\":null}} | pack.innerCount",
        "{\"pack\":{\"kind\":\"BOX\",\"innerCount\":1,\"content\":{\"value\":\"0\",\"unit\":\"L\"},\"label\":null}} | pack.content",
        "{\"pack\":{\"kind\":\"BOX\",\"innerCount\":1,\"content\":{\"value\":\"x\",\"unit\":\"L\"},\"label\":null}} | pack.content.value",
        "{\"pack\":{\"kind\":\"BOX\",\"innerCount\":1,\"content\":{\"value\":\"1\",\"unit\":\"L\"},\"label\":\"\"}} | pack.label",
        "{\"price\":{\"amount\":{\"amount\":\"-1\",\"currency\":\"KZT\"},\"per\":\"L\"}} | price.amount",
        "{\"price\":{\"amount\":{\"amount\":\"1.005\",\"currency\":\"KZT\"},\"per\":\"L\"}} | price.amount.amount",
        "{\"price\":{\"amount\":{\"amount\":\"1\",\"currency\":\"USD\"},\"per\":\"L\"}} | price.amount.currency",
        "{\"price\":{\"amount\":null,\"per\":null}}                           | price.per",
        "{\"total\":{\"amount\":\"1000000000000000\",\"currency\":\"KZT\"}} | total.amount",
        "{\"source\":{\"kind\":\"IMPORT\",\"label\":null,\"url\":\"javascript:alert(1)\"}} | source.url",
        "{\"source\":{\"label\":null,\"url\":null}}                           | source.kind",
        "{\"name\":{\"ru\":\"\",\"kk\":null}}                               | name.ru",
        "{\"name\":{\"ru\":\"Молоко\",\"kk\":\"\"}}                       | name.kk",
    })
    void aBadValueIsAFieldErrorInTheLanguageOfTheRequest(String json, String field) throws Exception {
        client().withHeader("Accept-Language", "kk").postRaw(URI, json)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.detail").value("Сұрау тексеруден өтпеді"))
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value(field))
                .andExpect(jsonPath("$.errors[0].message").value("Мән жарамсыз"))
                .andExpect(header().string("Content-Language", "kk"))
                .andExpect(content().string(not(containsString("kz.optibuy"))))
                .andExpect(content().string(not(containsString("javascript"))))
                .andExpect(content().string(not(containsString("abc"))))
                .andExpect(content().string(not(containsString("Exception"))));
    }

    /** A request type of a later task, with every shared value in it. */
    record Payload(Quantity need, PackSpec pack, Price price, Price unknownPrice, Tri coverage, DataSource source,
            LocalizedText name, Money total, List<Line> items) {
    }

    record Line(Quantity quantity) {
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
