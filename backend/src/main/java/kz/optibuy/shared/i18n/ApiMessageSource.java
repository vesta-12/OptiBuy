package kz.optibuy.shared.i18n;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.ResourceBundle;

import org.springframework.context.support.ResourceBundleMessageSource;

/**
 * Only ever opens our two bundles. Spring Security asks this source too, with whatever locale Tomcat
 * made of the request, before our resolver has a say. For {@code Accept-Language: *} that locale has no
 * bundle and the lookup would throw, and the JDK would keep a cache entry for good for every different
 * value a client without a session cares to send.
 */
final class ApiMessageSource extends ResourceBundleMessageSource {

    ApiMessageSource() {
        setBasename("messages");
        setDefaultEncoding(StandardCharsets.UTF_8.name());
        // The language of the server must not decide anything, and ApiMessages does the kk -> ru fallback.
        setFallbackToSystemLocale(false);
    }

    @Override
    protected ResourceBundle getResourceBundle(String basename, Locale locale) {
        return super.getResourceBundle(basename, ApiLanguages.of(locale.getLanguage()).orElse(ApiLanguages.DEFAULT));
    }
}
