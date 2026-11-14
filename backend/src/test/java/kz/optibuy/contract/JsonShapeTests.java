package kz.optibuy.contract;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class JsonShapeTests {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static List<String> diff(String actual, String expected) {
        return JsonShape.differences(read(actual), read(expected));
    }

    private static JsonNode read(String text) {
        return MAPPER.readTree(text);
    }

    @Test
    void equalShapesWithDifferentValuesMatch() {
        assertThat(diff("{\"a\":\"x\",\"b\":1,\"c\":true,\"d\":{\"e\":[1,2]}}",
                "{\"a\":\"y\",\"b\":7.5,\"c\":false,\"d\":{\"e\":[3]}}")).isEmpty();
    }

    @Test
    void aMissingKeyIsReported() {
        assertThat(diff("{\"a\":1}", "{\"a\":1,\"memberships\":[]}")).containsExactly("$.memberships: missing");
    }

    @Test
    void anExtraKeyIsReported() {
        assertThat(diff("{\"a\":1,\"extraField\":1}", "{\"a\":1}")).containsExactly("$.extraField: not in the contract");
    }

    @Test
    void aWrongKindIsReported() {
        assertThat(diff("{\"version\":\"3\"}", "{\"version\":3}"))
                .containsExactly("$.version: expected number, got string");
        assertThat(diff("{\"v\":[]}", "{\"v\":{}}")).containsExactly("$.v: expected object, got array");
        assertThat(diff("{\"v\":true}", "{\"v\":\"x\"}")).containsExactly("$.v: expected string, got boolean");
    }

    @Test
    void aWrongRootKindIsReported() {
        assertThat(diff("[]", "{}")).containsExactly("$: expected object, got array");
    }

    @Test
    void nullsMatchAnyKindOnEitherSide() {
        assertThat(diff("{\"phone\":null}", "{\"phone\":\"+7701\"}")).isEmpty();
        assertThat(diff("{\"phone\":\"+7701\"}", "{\"phone\":null}")).isEmpty();
        assertThat(diff("{\"o\":null}", "{\"o\":{\"a\":1}}")).isEmpty();
    }

    @Test
    void everyActualElementIsComparedWithTheFirstFixtureElement() {
        assertThat(diff("{\"items\":[{\"id\":1},{\"id\":2}]}", "{\"items\":[{\"id\":9},{\"other\":1}]}")).isEmpty();
        assertThat(diff("{\"items\":[{\"id\":1},{\"id\":\"2\",\"x\":1}]}", "{\"items\":[{\"id\":9}]}"))
                .containsExactlyInAnyOrder("$.items[1].id: expected number, got string", "$.items[1].x: not in the contract");
    }

    @Test
    void aWrongNestedElementIsReportedWithItsPath() {
        assertThat(diff("{\"memberships\":[{\"role\":\"OWNER\",\"permissions\":[1]}]}",
                "{\"memberships\":[{\"role\":\"OWNER\",\"permissions\":[\"A\"]}]}"))
                .containsExactly("$.memberships[0].permissions[0]: expected string, got number");
        assertThat(diff("{\"memberships\":[{\"role\":\"OWNER\"}]}",
                "{\"memberships\":[{\"role\":\"OWNER\",\"permissions\":[\"A\"]}]}"))
                .containsExactly("$.memberships[0].permissions: missing");
    }

    @Test
    void anEmptyFixtureArrayAcceptsAnything() {
        assertThat(diff("{\"items\":[1,{\"a\":2},\"x\"]}", "{\"items\":[]}")).isEmpty();
    }

    @Test
    void anEmptyActualArrayIsFineAgainstANonEmptyFixture() {
        assertThat(diff("{\"items\":[]}", "{\"items\":[{\"id\":1}]}")).isEmpty();
    }

    @Test
    void allDifferencesAreCollected() {
        assertThat(diff("{\"a\":\"1\",\"z\":1}", "{\"a\":1,\"b\":2}")).containsExactlyInAnyOrder("$.b: missing",
                "$.z: not in the contract", "$.a: expected number, got string");
    }
}
