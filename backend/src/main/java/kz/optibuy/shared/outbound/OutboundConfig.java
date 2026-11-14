package kz.optibuy.shared.outbound;

import java.time.Clock;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import kz.optibuy.shared.logging.LogContext;

/** Settings, the SMTP sender, the worker and the cleanup of the outbound queue ({@code B0-09}), its metrics ({@code B0-10}). */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(OutboundProperties.class)
class OutboundConfig {

    /** Registered by Spring Boot in the meter registry: {@code /actuator/metrics} on the management port. */
    @Bean
    OutboundMetrics outboundMetrics(JdbcTemplate jdbc) {
        return new OutboundMetrics(jdbc, Clock.systemUTC());
    }

    /** Without {@code spring.mail.host} there is no {@link JavaMailSender}, and the start fails here, visibly. */
    @Bean
    @ConditionalOnBooleanProperty("optibuy.outbound.mail.enabled")
    EmailSender smtpEmailSender(JavaMailSender mail, OutboundProperties properties) {
        return new SmtpEmailSender(mail, properties.mail());
    }

    /** Off in the tests: they drive {@link OutboundProcessor} themselves, and a cached context would keep sending. */
    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    @ConditionalOnBooleanProperty(name = "optibuy.outbound.worker.enabled", matchIfMissing = true)
    static class Worker {

        @Bean
        OutboundWorker outboundWorker(OutboundProcessor processor, OutboundProperties properties) {
            return new OutboundWorker(processor, properties.worker());
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    @ConditionalOnBooleanProperty(name = "optibuy.outbound.cleanup.enabled", matchIfMissing = true)
    static class Cleanup {

        private final OutboundCleanup cleanup;

        Cleanup(OutboundCleanup cleanup) {
            this.cleanup = cleanup;
        }

        @Scheduled(fixedDelayString = "${optibuy.outbound.cleanup.interval}",
                initialDelayString = "${optibuy.outbound.cleanup.interval}")
        void run() {
            try (LogContext.Scope ignored = LogContext.job("outbound-cleanup")) {
                cleanup.removeFinished();
            }
        }
    }
}
