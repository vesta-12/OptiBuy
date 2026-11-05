package kz.optibuy.shared.i18n;

import java.util.Arrays;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSource;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.context.NoSuchMessageException;
import org.springframework.context.support.DefaultMessageSourceResolvable;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

/**
 * The texts of the API from {@code messages_ru} and {@code messages_kk}. A key missing in Kazakh falls
 * back to Russian. A key missing in Russian or a broken text is a bug that {@code MessageBundleTests}
 * is there to catch; if one gets through anyway, the client gets a generic text and the status of the
 * error stays right, and neither the key nor English reaches the client.
 */
@Component
public class ApiMessages {

    /** Field errors whose constraint has no text of its own. */
    public static final String INVALID_VALUE = "VALIDATION.invalid";

    private static final Logger log = LoggerFactory.getLogger(ApiMessages.class);

    private static final String GENERIC = "GENERIC_ERROR";
    private static final String LAST_RESORT = "Не удалось выполнить запрос";

    private final MessageSource messages;

    public ApiMessages(MessageSource messages) {
        this.messages = messages;
    }

    /** A text and the language it really came out in, which is not always the requested one. */
    public record Localized(String text, Locale language) {

        /** Says what language this is and that another request could get another one. */
        public void addTo(HttpHeaders headers) {
            headers.set(HttpHeaders.CONTENT_LANGUAGE, language.toLanguageTag());
            headers.add(HttpHeaders.VARY, HttpHeaders.ACCEPT_LANGUAGE);
        }
    }

    public Localized text(String key, Object[] args, Locale requested) {
        return resolve(new DefaultMessageSourceResolvable(new String[] {key}, args), requested, GENERIC, key);
    }

    /**
     * A field error by its codes ({@code Size.password}, {@code Size}…). Its default message is
     * deliberately not used: that is the framework's English.
     */
    public Localized field(MessageSourceResolvable error, Locale requested) {
        String[] codes = error.getCodes() == null ? new String[0] : error.getCodes();
        return resolve(new DefaultMessageSourceResolvable(codes, error.getArguments()), requested, INVALID_VALUE, null);
    }

    private Localized resolve(MessageSourceResolvable message, Locale requested, String otherwise, String expectedKey) {
        Locale language = ApiLanguages.of(requested.getLanguage()).orElse(ApiLanguages.DEFAULT);
        Localized found = find(message, language);
        if (found != null) {
            return found;
        }
        if (expectedKey != null) {
            log.warn("No Russian text for message key {}", expectedKey);
        }
        Localized fallback = find(new DefaultMessageSourceResolvable(otherwise), language);
        return fallback != null ? fallback : new Localized(LAST_RESORT, ApiLanguages.DEFAULT);
    }

    private Localized find(MessageSourceResolvable message, Locale language) {
        for (Locale candidate : language.equals(ApiLanguages.DEFAULT)
                ? new Locale[] {ApiLanguages.DEFAULT} : new Locale[] {language, ApiLanguages.DEFAULT}) {
            try {
                return new Localized(messages.getMessage(message, candidate), candidate);
            } catch (NoSuchMessageException missing) {
                // try the next language
            } catch (IllegalArgumentException broken) {
                log.error("A text cannot be formatted: {}", Arrays.toString(message.getCodes()));
                return null;
            }
        }
        return null;
    }
}
