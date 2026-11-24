package kz.optibuy.analytics.service;

import java.time.Clock;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import kz.optibuy.analytics.persistence.AnalyticsStore;
import kz.optibuy.shared.logging.LogContext;

/**
 * Wiring of the module (D-40). The cleanup is a background job that is off in the tests: the shared context stays alive between
 * test classes, and a job that deletes rows would change the database under the route checks. The tests call it themselves.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AnalyticsProperties.class)
class AnalyticsConfig {

    @Bean
    AnalyticsCleanup analyticsCleanup(AnalyticsStore store, AnalyticsProperties properties) {
        return new AnalyticsCleanup(store, properties, Clock.systemUTC());
    }

    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    @ConditionalOnBooleanProperty(name = "optibuy.analytics.cleanup.enabled", matchIfMissing = true)
    static class Cleanup {

        private final AnalyticsCleanup cleanup;

        Cleanup(AnalyticsCleanup cleanup) {
            this.cleanup = cleanup;
        }

        @Scheduled(fixedDelayString = "${optibuy.analytics.cleanup.interval:PT6H}", initialDelayString = "${optibuy.analytics.cleanup.interval:PT6H}")
        void run() {
            try (LogContext.Scope ignored = LogContext.job("analytics-cleanup")) {
                cleanup.run();
            }
        }
    }
}
