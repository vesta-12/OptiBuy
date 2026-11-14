package kz.optibuy.shared.logging;

import jakarta.servlet.DispatcherType;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

/** B0-10: the request id and the request log. The log format itself is in {@code application.yml}. */
@Configuration(proxyBeanMethods = false)
class LoggingConfig {

    /**
     * First of all filters, so that the id is in the MDC and in the response before any other filter can log or
     * answer: the body limit ({@code HIGHEST_PRECEDENCE + 10}), the observation filter, Spring Security.
     */
    static final int REQUEST_LOG_ORDER = Ordered.HIGHEST_PRECEDENCE;

    @Bean
    FilterRegistrationBean<RequestLogFilter> requestLogFilter() {
        FilterRegistrationBean<RequestLogFilter> registration = new FilterRegistrationBean<>(new RequestLogFilter());
        registration.setOrder(REQUEST_LOG_ORDER);
        registration.setDispatcherTypes(DispatcherType.REQUEST, DispatcherType.ERROR);
        return registration;
    }
}
