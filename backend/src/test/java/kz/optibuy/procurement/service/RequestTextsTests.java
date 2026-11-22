package kz.optibuy.procurement.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.Test;
import org.springframework.context.support.ResourceBundleMessageSource;

import kz.optibuy.catalog.SaleUnit;
import kz.optibuy.procurement.service.RequestTexts.TextLine;
import kz.optibuy.shared.i18n.ApiMessages;
import kz.optibuy.shared.measure.MeasureUnit;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** D-33: a line of a request is "Name (brand) — N × sale unit" or "Name — 2,5 kg", and holds no price. */
class RequestTextsTests {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Locale RU = Locale.forLanguageTag("ru");
    private static final Locale KK = Locale.forLanguageTag("kk");
    private static final JsonNode ADDRESS = JSON.readTree("{\"city\":\"ALMATY\",\"street\":\"ул. Абая\",\"building\":\"10\"}");

    private final RequestTexts texts = new RequestTexts(new ApiMessages(messageSource()));

    private static ResourceBundleMessageSource messageSource() {
        ResourceBundleMessageSource source = new ResourceBundleMessageSource();
        source.setBasename("messages");
        source.setDefaultEncoding("UTF-8");
        source.setFallbackToSystemLocale(false);
        return source;
    }

    private String text(Locale language, TextLine... lines) {
        return texts.generate(language, "Кафе", RequestTexts.Fulfillment.delivery(ADDRESS), LocalDate.of(2026, 11, 22), List.of(lines), List.of());
    }

    @Test
    void aPackLineHasTheNameTheBrandAndTheNumberOfUnits() {
        String text = text(RU, new TextLine("Молоко 3,2 %", "Алатау", SaleUnit.pack("Бутылка 1,5 л"), new BigDecimal("3")));

        assertThat(text).contains("1. Молоко 3,2 % (Алатау) — 3 × Бутылка 1,5 л")
                .contains("Желаемая дата доставки: 22.11.2026.").contains("Нужна доставка: Алматы, ул. Абая, 10.");
    }

    @Test
    void aWeightLineHasADecimalCommaAndTheUnit() {
        String text = text(RU, new TextLine("Помидоры", null, SaleUnit.weight(MeasureUnit.KG, new BigDecimal("0.5"), BigDecimal.ONE, "кг"),
                new BigDecimal("2.5")));

        assertThat(text).contains("1. Помидоры — 2,5 кг").doesNotContain("(");
    }

    @Test
    void aBrandThatTheNameAlreadyHoldsIsNotRepeated() {
        String text = text(RU, new TextLine("Молоко Алатау 1 л", "алатау", SaleUnit.pack("Бутылка 1 л"), BigDecimal.TEN));

        assertThat(text).contains("1. Молоко Алатау 1 л — 10 × Бутылка 1 л").doesNotContain("(алатау)");
    }

    @Test
    void theTextIsInKazakhToo() {
        String text = text(KK, new TextLine("Сүт", null, SaleUnit.pack("Бөтелке 1 л"), BigDecimal.TWO));

        assertThat(text).contains("1. Сүт — 2 × Бөтелке 1 л").contains("Жеткізу қажет: Алматы");
    }

    private static final TextLine MILK = new TextLine("Молоко", null, SaleUnit.pack("Бутылка 1 л"), BigDecimal.ONE);

    @Test
    void pickupSaysWeComeOurselvesWithTheAddressOfTheSupplierAndNotOfTheBranch() throws Exception {
        String ru = texts.generate(RU, "Кафе", RequestTexts.Fulfillment.pickup("Алматы, Розыбакиева, 5"), LocalDate.of(2026, 11, 22),
                List.of(MILK), List.of());
        String kk = texts.generate(KK, "Кафе", RequestTexts.Fulfillment.pickup("Алматы, Розыбакиев, 5"), LocalDate.of(2026, 11, 22),
                List.of(MILK), List.of());

        assertThat(ru).contains("Самовывоз: заберём сами.").contains("Адрес: Алматы, Розыбакиева, 5.").doesNotContain("Нужна доставка")
                .doesNotContain("Абая");
        assertThat(kk).contains("Өзін-өзі алып кету").contains("Мекенжай: Алматы, Розыбакиев, 5.").doesNotContain("Жеткізу қажет");
    }

    @Test
    void pickupWithoutAnAddressOfTheSupplierHasNoAddressLine() throws Exception {
        String text = texts.generate(RU, "Кафе", RequestTexts.Fulfillment.pickup(null), null, List.of(MILK), List.of());

        assertThat(text).contains("Самовывоз: заберём сами.").doesNotContain("Адрес:");
    }

    @Test
    void anotherAddressAddsTheQuestionAboutCostAndTerm() throws Exception {
        assertThat(texts.questions(RU, List.of("OTHER_ADDRESS"), List.of(), List.of(), null))
                .containsExactly("Доставка по другому адресу — подтвердите стоимость и срок.");
        assertThat(texts.questions(KK, List.of("OTHER_ADDRESS"), List.of(), List.of(), null)).hasSize(1);
    }

    @Test
    void questionsNameWhatIsUnknown() {
        List<String> questions = texts.questions(RU, List.of("PRICE", "DELIVERY", "MINIMUM_ORDER"), List.of("Кефир"), List.of(),
                LocalDate.of(2026, 11, 22));

        assertThat(questions).hasSize(3);
        assertThat(questions.getFirst()).contains("Кефир");
    }
}
