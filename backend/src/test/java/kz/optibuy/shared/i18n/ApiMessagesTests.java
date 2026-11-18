package kz.optibuy.shared.i18n;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Locale;
import java.util.ResourceBundle;

import org.junit.jupiter.api.Test;
import org.springframework.context.support.DefaultMessageSourceResolvable;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.validation.FieldError;

class ApiMessagesTests {

    private final StaticMessageSource source = new StaticMessageSource();
    private final ApiMessages messages = new ApiMessages(source);
    private final ApiMessages real = new ApiMessages(LocalizationConfig.messageSource());

    @Test
    void aTextComesInTheRequestedLanguage() {
        source.addMessage("KEY", ApiLanguages.RU, "по-русски");
        source.addMessage("KEY", ApiLanguages.KK, "қазақша");

        assertThat(messages.text("KEY", null, ApiLanguages.KK)).isEqualTo(new ApiMessages.Localized("қазақша", ApiLanguages.KK));
        assertThat(messages.text("KEY", null, ApiLanguages.RU)).isEqualTo(new ApiMessages.Localized("по-русски", ApiLanguages.RU));
    }

    @Test
    void aMissingKazakhTextFallsBackToRussianAndSaysSo() {
        source.addMessage("KEY", ApiLanguages.RU, "по-русски");

        assertThat(messages.text("KEY", null, ApiLanguages.KK)).isEqualTo(new ApiMessages.Localized("по-русски", ApiLanguages.RU));
    }

    /** D-28: Russian is the fallback of a missing Kazakh text, and the response header tells the client. */
    @Test
    void theFallbackToRussianIsReportedInContentLanguage() {
        source.addMessage("KEY", ApiLanguages.RU, "по-русски");
        org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();

        ApiMessages.Localized found = messages.text("KEY", null, ApiLanguages.KK);
        found.addTo(headers);

        assertThat(found.text()).isEqualTo("по-русски");
        assertThat(headers.getFirst("Content-Language")).isEqualTo("ru");
        assertThat(headers.getFirst("Vary")).isEqualTo("Accept-Language");
    }

    @Test
    void anotherLanguageMeansRussian() {
        source.addMessage("KEY", ApiLanguages.RU, "по-русски");

        assertThat(messages.text("KEY", null, Locale.ENGLISH).text()).isEqualTo("по-русски");
    }

    @Test
    void aMissingRussianTextGivesTheGenericTextAndNeverTheKey() {
        source.addMessage("GENERIC_ERROR", ApiLanguages.RU, "общий текст");

        ApiMessages.Localized text = messages.text("NO_SUCH_KEY", null, ApiLanguages.RU);

        assertThat(text.text()).isEqualTo("общий текст").doesNotContain("NO_SUCH_KEY");
    }

    @Test
    void withNoTextsAtAllThereIsStillAReadableRussianText() {
        ApiMessages.Localized text = messages.text("NO_SUCH_KEY", null, ApiLanguages.KK);

        assertThat(text).isEqualTo(new ApiMessages.Localized("Не удалось выполнить запрос", ApiLanguages.RU));
    }

    @Test
    void argumentsAreNotInterpreted() {
        assertThat(real.text("VALIDATION.typeMismatch", new Object[] {"{0} ' {1,number}"}, ApiLanguages.RU).text())
                .isEqualTo("Недопустимое значение «{0} ' {1,number}»");
    }

    /** The framework asks the same source with any locale at all, and that must not throw. */
    @Test
    void theMessageSourceAnswersForAnyLocale() {
        for (Locale locale : new Locale[] {Locale.ROOT, Locale.ENGLISH, Locale.of("*"), Locale.of("tr", "TR")}) {
            assertThat(LocalizationConfig.messageSource().getMessage("NO_SUCH_KEY", null, "default", locale)).isEqualTo("default");
        }
    }

    /** Every value a client can send must end in one of our bundles, or the JDK caches it for good. */
    @Test
    void everyLocaleOpensOneOfTheTwoBundles() {
        ApiMessageSource source = new ApiMessageSource();
        ResourceBundle russian = source.getResourceBundle("messages", ApiLanguages.RU);
        ResourceBundle kazakh = source.getResourceBundle("messages", ApiLanguages.KK);

        assertThat(russian).isNotSameAs(kazakh);
        assertThat(source.getResourceBundle("messages", Locale.of("kk", "KZ", "v0000001"))).isSameAs(kazakh);
        for (Locale locale : new Locale[] {Locale.ROOT, Locale.ENGLISH, Locale.of("*"), Locale.of("ru", "", "v0000002"), Locale.of("x", "", "v0000003")}) {
            assertThat(source.getResourceBundle("messages", locale)).isSameAs(russian);
        }
    }

    @Test
    void aBrokenKazakhTextFallsBackToRussian() {
        source.addMessage("KEY", ApiLanguages.KK, "мән {0,number,#}");
        source.addMessage("KEY", ApiLanguages.RU, "значение {0}");

        assertThat(messages.text("KEY", new Object[] {"not a number"}, ApiLanguages.KK))
                .isEqualTo(new ApiMessages.Localized("значение not a number", ApiLanguages.RU));
    }

    /** A wrong argument for a text must not lose the status of the error being reported. */
    @Test
    void aTextThatCannotBeFormattedGivesTheGenericText() {
        source.addMessage("KEY", ApiLanguages.RU, "значение {0,number,#}");
        source.addMessage("GENERIC_ERROR", ApiLanguages.RU, "общий текст");

        assertThat(messages.text("KEY", new Object[] {"not a number"}, ApiLanguages.RU).text()).isEqualTo("общий текст");
    }

    // ---------------------------------------------------------------- field errors

    @Test
    void aFieldTextMissingInKazakhFallsBackToRussian() {
        source.addMessage("NotBlank", ApiLanguages.RU, "по-русски");
        FieldError error = new FieldError("request", "name", null, false, new String[] {"NotBlank"}, new Object[0], "must not be blank");

        assertThat(messages.field(error, ApiLanguages.KK)).isEqualTo(new ApiMessages.Localized("по-русски", ApiLanguages.RU));
    }

    @Test
    void aFieldErrorUsesItsMostSpecificCode() {
        FieldError error = new FieldError("request", "password", null, false,
                new String[] {"Size.request.password", "Size.password", "Size.java.lang.String", "Size"},
                new Object[] {new DefaultMessageSourceResolvable(new String[] {"password"}, "password"), 2147483647, 12}, "size must be between 12 and 2147483647");

        assertThat(real.field(error, ApiLanguages.RU).text()).isEqualTo("Пароль должен содержать не менее 12 символов");
    }

    @Test
    void numbersInATextHaveNoGrouping() {
        FieldError error = new FieldError("request", "name", null, false, new String[] {"Size"},
                new Object[] {new DefaultMessageSourceResolvable(new String[] {"name"}, "name"), 1000, 0}, "size must be between 0 and 1000");

        assertThat(real.field(error, ApiLanguages.RU).text()).isEqualTo("Длина не должна превышать 1000");
        assertThat(real.field(error, ApiLanguages.KK).text()).contains("1000");
    }

    /** The default message of a constraint is the framework's English and must not reach the client. */
    @Test
    void aConstraintWithoutATextGetsTheGenericOneAndNotTheDefaultMessage() {
        FieldError error = new FieldError("request", "age", null, false, new String[] {"SomeNewConstraint"},
                new Object[0], "must be something in English");

        assertThat(real.field(error, ApiLanguages.RU).text()).isEqualTo("Недопустимое значение");
        assertThat(real.field(error, ApiLanguages.KK).text()).isEqualTo("Мән жарамсыз");
    }

    @Test
    void aFieldErrorWithoutCodesGetsTheGenericText() {
        FieldError error = new FieldError("request", "age", "must be something in English");

        assertThat(real.field(error, ApiLanguages.RU).text()).isEqualTo("Недопустимое значение");
    }
}
