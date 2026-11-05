package kz.optibuy.shared.measure;

import java.util.Locale;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import kz.optibuy.shared.i18n.ApiLanguages;
import kz.optibuy.shared.money.InvalidValueException;

/**
 * A text in Russian and, if it has been translated, in Kazakh ({@code D-17}). Russian is required.
 * A missing translation is {@code null}, not an empty string, and the values are kept as they came.
 * <p>
 * The language of a request is chosen in {@code shared.i18n}; this type only answers for a given one.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record LocalizedText(String ru, String kk) {

    public LocalizedText {
        if (ru == null || ru.isBlank()) {
            throw new InvalidValueException("ru", "A text must have a Russian version");
        }
        if (kk != null && kk.isBlank()) {
            throw new InvalidValueException("kk", "A missing translation is null, not an empty string");
        }
    }

    public static LocalizedText ofRussian(String ru) {
        return new LocalizedText(ru, null);
    }

    /** The text for a language: Russian for every language other than Kazakh and when there is no translation. */
    public String in(Locale language) {
        return kk != null && ApiLanguages.KK.getLanguage().equals(language.getLanguage()) ? kk : ru;
    }
}
