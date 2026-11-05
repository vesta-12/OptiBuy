package kz.optibuy.shared.i18n;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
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
        return new ApiMessageSource();
    }
}
