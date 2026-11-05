package kz.optibuy.shared.i18n;

import java.nio.charset.StandardCharsets;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.web.servlet.DispatcherServlet;
import org.springframework.web.servlet.LocaleResolver;

/** Replaces Boot's fixed locale and its message source, which needs a {@code messages.properties} we do not have. */
@Configuration(proxyBeanMethods = false)
public class LocalizationConfig {

    @Bean(DispatcherServlet.LOCALE_RESOLVER_BEAN_NAME)
    LocaleResolver localeResolver(ObjectProvider<ProfileLocaleProvider> profile) {
        return new ApiLocaleResolver(profile);
    }

    @Bean
    public static MessageSource messageSource() {
        ResourceBundleMessageSource source = new ResourceBundleMessageSource();
        source.setBasename("messages");
        source.setDefaultEncoding(StandardCharsets.UTF_8.name());
        // every text goes through MessageFormat, so an apostrophe does not mean one thing here and another there
        source.setAlwaysUseMessageFormat(true);
        // The language of the server must not decide anything, and ApiMessages does the kk -> ru fallback.
        source.setFallbackToSystemLocale(false);
        // Spring Security asks this source too, with the locale Tomcat made of the request. For
        // "Accept-Language: *" that locale has no bundle, and without a default the lookup throws.
        source.setDefaultLocale(ApiLanguages.DEFAULT);
        return source;
    }
}
