package kz.optibuy.procurement.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;

import kz.optibuy.shared.i18n.ApiMessages;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Q-04: the pack is described once in a line of a request text. */
class RequestTextsTests {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Locale RU = Locale.forLanguageTag("ru");
    private static final Locale KK = Locale.forLanguageTag("kk");

    private final RequestTexts texts = new RequestTexts(new ApiMessages(messageSource()));

    private static ResourceBundleMessageSource messageSource() {
        ResourceBundleMessageSource source = new ResourceBundleMessageSource();
        source.setBasename("messages");
        source.setDefaultEncoding("UTF-8");
        source.setFallbackToSystemLocale(false);
        return source;
    }

    private String text(Locale language, String name, String packJson, long packs, String purchased, String overbuyJson) {
        JsonNode line = JSON.readTree("{\"name\":\"" + name + "\",\"pack\":" + packJson + ",\"packs\":" + packs
                + ",\"purchasedQuantity\":" + purchased + ",\"neededQuantity\":{\"value\":\"10\",\"unit\":\"L\"}"
                + (overbuyJson == null ? "" : ",\"overbuy\":" + overbuyJson) + "}");
        JsonNode address = JSON.readTree("{\"city\":\"ALMATY\",\"street\":\"ул. Абая\",\"building\":\"10\"}");
        return texts.generate(language, "Кафе", address, LocalDate.of(2026, 11, 22), List.of(line), List.of());
    }

    @Test
    void aPackThatTheNameAlreadyHoldsIsNotRepeated() {
        String text = text(RU, "Масло оливковое 500 мл", "{\"label\":\"500 мл\",\"content\":{\"value\":\"500\",\"unit\":\"ML\"}}", 20,
                "{\"value\":\"10\",\"unit\":\"L\"}", null);

        assertThat(text).contains("1. Масло оливковое 500 мл — 20 уп. (всего 10 л)").doesNotContain("500 мл, 500 мл");
    }

    @Test
    void theComparisonIgnoresCaseCommasAndSpaces() {
        assertThat(RequestTexts.containsNormalized("Молоко 3,2 %  1 Л", "1 л")).isTrue();
        assertThat(RequestTexts.containsNormalized("Кефир 2,5 % 1 л", "2.5 % 1 л")).isFalse();
        assertThat(RequestTexts.containsNormalized("Молоко", "")).isFalse();
    }

    @Test
    void aPackThatTheNameDoesNotHoldIsPrintedOnce() {
        String text = text(RU, "Масло подсолнечное рафинированное", "{\"label\":\"ящик 6 × 1 л\",\"content\":{\"value\":\"1\",\"unit\":\"L\"}}",
                3, "{\"value\":\"18\",\"unit\":\"L\"}", null);

        assertThat(text).contains("1. Масло подсолнечное рафинированное — 3 уп. по ящик 6 × 1 л (всего 18 л)");
    }

    @Test
    void overbuyKeepsWhatIsNeededInBothForms() {
        String shortForm = text(RU, "Масло оливковое 500 мл", "{\"label\":\"500 мл\",\"content\":{\"value\":\"500\",\"unit\":\"ML\"}}", 24,
                "{\"value\":\"12\",\"unit\":\"L\"}", "{\"value\":\"2\",\"unit\":\"L\"}");
        String longForm = text(RU, "Масло подсолнечное", "{\"label\":\"ящик 6 × 1 л\",\"content\":{\"value\":\"1\",\"unit\":\"L\"}}", 2,
                "{\"value\":\"12\",\"unit\":\"L\"}", "{\"value\":\"2\",\"unit\":\"L\"}");

        assertThat(shortForm).contains("— 24 уп. (всего 12 л, нужно 10 л)");
        assertThat(longForm).contains("— 2 уп. по ящик 6 × 1 л (всего 12 л, нужно 10 л)");
    }

    @Test
    void kazakhHasBothFormsToo() {
        String shortForm = text(KK, "Масло оливковое 500 мл", "{\"label\":\"500 мл\",\"content\":{\"value\":\"500\",\"unit\":\"ML\"}}", 20,
                "{\"value\":\"10\",\"unit\":\"L\"}", null);
        String longForm = text(KK, "Масло", "{\"label\":\"ящик 6 × 1 л\",\"content\":{\"value\":\"1\",\"unit\":\"L\"}}", 3,
                "{\"value\":\"18\",\"unit\":\"L\"}", null);

        assertThat(shortForm).contains("1. Масло оливковое 500 мл — 20 қаптама (жалпы 10").doesNotContain("500 мл, 500 мл");
        assertThat(longForm).contains("1. Масло — 3 қаптама, әрқайсысы ящик 6 × 1 л (жалпы 18");
    }
}
