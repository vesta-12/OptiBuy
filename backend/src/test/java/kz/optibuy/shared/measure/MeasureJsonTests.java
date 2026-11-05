package kz.optibuy.shared.measure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import kz.optibuy.shared.money.Money;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/** The shape of {@code docs/api/README.md}, with a plain mapper. {@code MeasureHttpTests} goes through the application. */
class MeasureJsonTests {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final Money KZT_7200 = Money.of("7200", "KZT");
    private static final Quantity ONE_LITRE = Quantity.of("1", MeasureUnit.L);

    static Stream<Arguments> shapes() {
        return Stream.of(
                Arguments.of(Quantity.of("1.50", MeasureUnit.L), "{\"value\":\"1.5\",\"unit\":\"L\"}"),
                Arguments.of(Quantity.of("20.00", MeasureUnit.KG), "{\"value\":\"20\",\"unit\":\"KG\"}"),
                Arguments.of(Quantity.of("0", MeasureUnit.PCS), "{\"value\":\"0\",\"unit\":\"PCS\"}"),
                Arguments.of(Quantity.of("-4", MeasureUnit.L), "{\"value\":\"-4\",\"unit\":\"L\"}"),
                // the smallest and the largest value: BigDecimal must not write an exponent
                Arguments.of(Quantity.of("0.000001", MeasureUnit.ML), "{\"value\":\"0.000001\",\"unit\":\"ML\"}"),
                Arguments.of(Quantity.of("999999999999.999999", MeasureUnit.G), "{\"value\":\"999999999999.999999\",\"unit\":\"G\"}"),
                Arguments.of(Quantity.of("1000000", MeasureUnit.G), "{\"value\":\"1000000\",\"unit\":\"G\"}"),
                Arguments.of(new PackSpec(PackKind.CRATE, 6, ONE_LITRE, "6 × 1 л"),
                        "{\"kind\":\"CRATE\",\"innerCount\":6,\"content\":{\"value\":\"1\",\"unit\":\"L\"},\"label\":\"6 × 1 л\"}"),
                Arguments.of(PackSpec.of(PackKind.BAG, 1, Quantity.of("25", MeasureUnit.KG)),
                        "{\"kind\":\"BAG\",\"innerCount\":1,\"content\":{\"value\":\"25\",\"unit\":\"KG\"},\"label\":null}"),
                Arguments.of(Price.known(KZT_7200, PriceBasis.PACK),
                        "{\"amount\":{\"amount\":\"7200.00\",\"currency\":\"KZT\"},\"per\":\"PACK\"}"),
                Arguments.of(Price.known(KZT_7200, PriceBasis.L),
                        "{\"amount\":{\"amount\":\"7200.00\",\"currency\":\"KZT\"},\"per\":\"L\"}"),
                Arguments.of(Price.unknown(PriceBasis.L), "{\"amount\":null,\"per\":\"L\"}"),
                Arguments.of(new DataSource(DataSource.Kind.CAFE_PRIVATE, "Прайс", "https://a.example"),
                        "{\"kind\":\"CAFE_PRIVATE\",\"label\":\"Прайс\",\"url\":\"https://a.example\"}"),
                Arguments.of(DataSource.of(DataSource.Kind.DEMO), "{\"kind\":\"DEMO\",\"label\":null,\"url\":null}"),
                Arguments.of(new LocalizedText("Молоко", "Сүт"), "{\"ru\":\"Молоко\",\"kk\":\"Сүт\"}"),
                Arguments.of(LocalizedText.ofRussian("Молоко"), "{\"ru\":\"Молоко\",\"kk\":null}"),
                Arguments.of(Money.of("1250.5", "KZT"), "{\"amount\":\"1250.50\",\"currency\":\"KZT\"}"));
    }

    @ParameterizedTest
    @MethodSource("shapes")
    void theShapeIsTheContractsAndSurvivesARoundTrip(Object value, String json) {
        assertThat(JSON.writeValueAsString(value)).isEqualTo(json);
        assertThat(JSON.readValue(json, value.getClass())).isEqualTo(value);
    }

    @Test
    void enumsAreWrittenByTheirCodes() {
        for (MeasureUnit unit : MeasureUnit.values()) {
            assertThat(JSON.writeValueAsString(unit)).isEqualTo("\"" + unit.name() + "\"");
        }
        for (PackKind kind : PackKind.values()) {
            assertThat(JSON.writeValueAsString(kind)).isEqualTo("\"" + kind.name() + "\"");
        }
        for (PriceBasis basis : PriceBasis.values()) {
            assertThat(JSON.writeValueAsString(basis)).isEqualTo("\"" + basis.name() + "\"");
        }
        for (Tri tri : Tri.values()) {
            assertThat(JSON.writeValueAsString(tri)).isEqualTo("\"" + tri.name() + "\"");
            assertThat(JSON.readValue("\"" + tri.name() + "\"", Tri.class)).isEqualTo(tri);
        }
    }

    // ---------------------------------------------------------------- what is not read

    private static void rejected(String json, Class<?> type) {
        assertThatThrownBy(() -> JSON.readValue(json, type)).as(json).isInstanceOf(JacksonException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{\"value\":1.5,\"unit\":\"L\"}",
        "{\"value\":20,\"unit\":\"L\"}",
        "{\"value\":true,\"unit\":\"L\"}",
        "{\"value\":[\"1\"],\"unit\":\"L\"}",
        "{\"value\":{},\"unit\":\"L\"}",
        "{\"value\":null,\"unit\":\"L\"}",
        "{\"unit\":\"L\"}",
        "{\"value\":\"\",\"unit\":\"L\"}",
        "{\"value\":\"abc\",\"unit\":\"L\"}",
        "{\"value\":\"1e3\",\"unit\":\"L\"}",
        "{\"value\":\"1E+1000000\",\"unit\":\"L\"}",
        "{\"value\":\"0.0000001\",\"unit\":\"L\"}",
        "{\"value\":\"1000000000000\",\"unit\":\"L\"}",
        "{\"value\":\"1\"}",
        "{\"value\":\"1\",\"unit\":null}",
        "{\"value\":\"1\",\"unit\":\"LITRE\"}",
        "{\"value\":\"1\",\"unit\":\"l\"}",
        "{\"value\":\"1\",\"unit\":\"\"}",
        "{\"value\":\"1\",\"unit\":0}",
        "{\"value\":\"1\",\"unit\":\"0\"}",
    })
    void aBadQuantity(String json) {
        rejected(json, Quantity.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{\"kind\":\"BOX\",\"innerCount\":6.5,\"content\":{\"value\":\"1\",\"unit\":\"L\"},\"label\":null}",
        "{\"kind\":\"BOX\",\"innerCount\":6.0,\"content\":{\"value\":\"1\",\"unit\":\"L\"},\"label\":null}",
        "{\"kind\":\"BOX\",\"innerCount\":\"6\",\"content\":{\"value\":\"1\",\"unit\":\"L\"},\"label\":null}",
        "{\"kind\":\"BOX\",\"innerCount\":0,\"content\":{\"value\":\"1\",\"unit\":\"L\"},\"label\":null}",
        "{\"kind\":\"BOX\",\"innerCount\":-1,\"content\":{\"value\":\"1\",\"unit\":\"L\"},\"label\":null}",
        "{\"kind\":\"BOX\",\"innerCount\":null,\"content\":{\"value\":\"1\",\"unit\":\"L\"},\"label\":null}",
        "{\"kind\":\"BOX\",\"content\":{\"value\":\"1\",\"unit\":\"L\"},\"label\":null}",
        "{\"kind\":\"BOX\",\"innerCount\":99999999999,\"content\":{\"value\":\"1\",\"unit\":\"L\"},\"label\":null}",
        "{\"kind\":\"BOX\",\"innerCount\":1,\"label\":null}",
        "{\"kind\":\"BOX\",\"innerCount\":1,\"content\":null,\"label\":null}",
        "{\"kind\":\"BOX\",\"innerCount\":1,\"content\":{\"value\":\"0\",\"unit\":\"L\"},\"label\":null}",
        "{\"kind\":\"BOX\",\"innerCount\":1,\"content\":{\"value\":\"1\",\"unit\":\"L\"},\"label\":\"\"}",
        "{\"innerCount\":1,\"content\":{\"value\":\"1\",\"unit\":\"L\"},\"label\":null}",
        "{\"kind\":\"CARTON\",\"innerCount\":1,\"content\":{\"value\":\"1\",\"unit\":\"L\"},\"label\":null}",
        "{\"kind\":0,\"innerCount\":1,\"content\":{\"value\":\"1\",\"unit\":\"L\"},\"label\":null}",
    })
    void aBadPackage(String json) {
        rejected(json, PackSpec.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{\"per\":\"L\"}",
        "{\"ammount\":{\"amount\":\"1\",\"currency\":\"KZT\"},\"per\":\"L\"}",
        "{\"amount\":null}",
        "{\"amount\":null,\"per\":null}",
        "{\"amount\":null,\"per\":\"BOX\"}",
        "{\"amount\":null,\"per\":0}",
        "{\"amount\":0,\"per\":\"L\"}",
        "{\"amount\":\"0\",\"per\":\"L\"}",
        "{\"amount\":1250.5,\"per\":\"L\"}",
        "{\"amount\":{\"amount\":1250.5,\"currency\":\"KZT\"},\"per\":\"L\"}",
        "{\"amount\":{\"amount\":null,\"currency\":\"KZT\"},\"per\":\"L\"}",
        "{\"amount\":{\"amount\":\"-1\",\"currency\":\"KZT\"},\"per\":\"L\"}",
        "{\"amount\":{\"amount\":\"1\",\"currency\":\"XX\"},\"per\":\"L\"}",
        "{\"amount\":{\"amount\":\"1.005\",\"currency\":\"KZT\"},\"per\":\"L\"}",
    })
    void aBadPrice(String json) {
        rejected(json, Price.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{\"amount\":1250.5,\"currency\":\"KZT\"}",
        "{\"amount\":1250,\"currency\":\"KZT\"}",
        "{\"amount\":\"1E+1000000\",\"currency\":\"KZT\"}",
        "{\"amount\":\"abc\",\"currency\":\"KZT\"}",
        "{\"amount\":\"1000000000000000\",\"currency\":\"KZT\"}",
        "{\"amount\":\"1\",\"currency\":\"USD\"}",
        "{\"amount\":\"1\",\"currency\":null}",
        "{\"amount\":\"1\"}",
        "{\"amount\":null,\"currency\":\"KZT\"}",
        "{\"currency\":\"KZT\"}",
    })
    void aBadMoney(String json) {
        rejected(json, Money.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"MAYBE\"", "\"yes\"", "\"\"", "true", "0"})
    void aBadTri(String json) {
        rejected(json, Tri.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{\"label\":null,\"url\":null}",
        "{\"kind\":\"WEB\",\"label\":null,\"url\":null}",
        "{\"kind\":0,\"label\":null,\"url\":null}",
        "{\"kind\":\"DEMO\",\"label\":\"\",\"url\":null}",
        "{\"kind\":\"IMPORT\",\"label\":null,\"url\":\"javascript:alert(1)\"}",
    })
    void aBadSource(String json) {
        rejected(json, DataSource.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"kk\":\"Сүт\"}", "{\"ru\":null,\"kk\":\"Сүт\"}", "{\"ru\":\"\",\"kk\":null}", "{\"ru\":\"Молоко\",\"kk\":\"\"}"})
    void aBadText(String json) {
        rejected(json, LocalizedText.class);
    }

    /** Hibernate's own mapper fails on unknown fields, unlike the mapper of the application. A rollback must survive it. */
    @Test
    void unknownFieldsAreIgnoredOnEverySharedTypeByHibernatesKindOfMapperToo() {
        JsonMapper hibernateLike = JsonMapper.builderWithJackson2Defaults().build();

        assertThat(hibernateLike.readValue("{\"value\":\"1\",\"unit\":\"L\",\"new\":1}", Quantity.class)).isEqualTo(ONE_LITRE);
        assertThat(hibernateLike.readValue("{\"kind\":\"BAG\",\"innerCount\":1,\"content\":{\"value\":\"1\",\"unit\":\"L\"},\"new\":1}", PackSpec.class))
                .isEqualTo(PackSpec.of(PackKind.BAG, 1, ONE_LITRE));
        assertThat(hibernateLike.readValue("{\"amount\":null,\"per\":\"L\",\"new\":1}", Price.class)).isEqualTo(Price.unknown(PriceBasis.L));
        assertThat(hibernateLike.readValue("{\"amount\":\"1\",\"currency\":\"KZT\",\"new\":1}", Money.class)).isEqualTo(Money.of("1", "KZT"));
        assertThat(hibernateLike.readValue("{\"kind\":\"DEMO\",\"new\":1}", DataSource.class)).isEqualTo(DataSource.of(DataSource.Kind.DEMO));
        assertThat(hibernateLike.readValue("{\"ru\":\"Молоко\",\"new\":1}", LocalizedText.class)).isEqualTo(LocalizedText.ofRussian("Молоко"));
    }

    /** The strict rules hold with that mapper as well: they are on the types, not in a configuration. */
    @ParameterizedTest
    @ValueSource(strings = {"{\"value\":1.5,\"unit\":\"L\"}", "{\"value\":\"1\",\"unit\":0}", "{\"value\":\"1\",\"unit\":\"LITRE\"}"})
    void theStrictRulesDoNotDependOnTheMapper(String json) {
        JsonMapper hibernateLike = JsonMapper.builderWithJackson2Defaults().build();

        assertThatThrownBy(() -> hibernateLike.readValue(json, Quantity.class)).isInstanceOf(JacksonException.class);
    }

    /** An unknown price says so with an explicit null. */
    @Test
    void anExplicitNullIsAnUnknownPrice() {
        assertThat(JSON.readValue("{\"amount\":null,\"per\":\"PACK\"}", Price.class)).isEqualTo(Price.unknown(PriceBasis.PACK));
    }

    @Test
    void aTextWithoutTheKazakhFieldHasNoTranslation() {
        assertThat(JSON.readValue("{\"ru\":\"Молоко\"}", LocalizedText.class).kk()).isNull();
    }
}
