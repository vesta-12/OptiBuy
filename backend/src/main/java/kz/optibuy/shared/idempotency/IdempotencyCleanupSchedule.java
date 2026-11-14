package kz.optibuy.shared.idempotency;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import kz.optibuy.shared.logging.LogContext;

/**
 * Runs {@link IdempotencyCleanup} every {@code optibuy.idempotency.cleanup.interval}. Off when
 * {@code optibuy.idempotency.cleanup.enabled=false}: the tests do that, because a job that deletes rows at a
 * random moment would change the database under the checks that compare its state before and after a request.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnBooleanProperty(name = "optibuy.idempotency.cleanup.enabled", matchIfMissing = true)
class IdempotencyCleanupSchedule {

    private final IdempotencyCleanup cleanup;

    IdempotencyCleanupSchedule(IdempotencyCleanup cleanup) {
        this.cleanup = cleanup;
    }

    @Scheduled(fixedDelayString = "${optibuy.idempotency.cleanup.interval}",
            initialDelayString = "${optibuy.idempotency.cleanup.interval}")
    void run() {
        try (LogContext.Scope ignored = LogContext.job("idempotency-cleanup")) {
            cleanup.removeExpired();
        }
    }
}
