package kz.optibuy.shared.ratelimit;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import kz.optibuy.shared.logging.LogContext;

/**
 * Runs {@link RateLimitCleanup} every {@code optibuy.rate-limit.cleanup.interval}. Off when
 * {@code optibuy.rate-limit.cleanup.enabled=false}: the tests do that and call the cleanup themselves.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnBooleanProperty(name = "optibuy.rate-limit.cleanup.enabled", matchIfMissing = true)
class RateLimitCleanupSchedule {

    private final RateLimitCleanup cleanup;

    RateLimitCleanupSchedule(RateLimitCleanup cleanup) {
        this.cleanup = cleanup;
    }

    @Scheduled(fixedDelayString = "${optibuy.rate-limit.cleanup.interval}",
            initialDelayString = "${optibuy.rate-limit.cleanup.interval}")
    void run() {
        try (LogContext.Scope ignored = LogContext.job("rate-limit-cleanup")) {
            cleanup.removeExpired();
        }
    }
}
