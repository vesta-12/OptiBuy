package kz.optibuy.shared.idempotency;

import java.time.Clock;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Deletes expired keys. Each batch is its own short transaction, so the cleanup never holds many rows or a long
 * transaction, and several instances may run it at once: a row one of them holds is skipped by the others. An
 * expired key is already ignored by {@link Idempotency}, so the cleanup only controls the size of the table.
 * The schedule is in {@link IdempotencyCleanupSchedule}.
 */
@Component
public class IdempotencyCleanup {

    private static final Logger log = LoggerFactory.getLogger(IdempotencyCleanup.class);

    private final IdempotencyStore store;
    private final IdempotencyProperties properties;
    private final Clock clock;
    private final TransactionTemplate transaction;

    IdempotencyCleanup(IdempotencyStore store, IdempotencyProperties properties, PlatformTransactionManager transactionManager,
            ObjectProvider<Clock> clock) {
        this.store = store;
        this.properties = properties;
        this.clock = clock.getIfAvailable(Clock::systemUTC);
        this.transaction = new TransactionTemplate(transactionManager);
    }

    /** Deletes the keys that expired by now. */
    public int removeExpired() {
        return removeExpired(clock.instant());
    }

    /**
     * Deletes the keys with {@code expires_at <= now}, batch after batch, until a batch comes back short.
     *
     * @return the number of deleted keys
     */
    public int removeExpired(Instant now) {
        int batchSize = properties.cleanup().batchSize();
        int total = 0;
        int deleted;
        do {
            Integer batch = transaction.execute(status -> store.deleteExpiredBatch(now, batchSize));
            deleted = batch == null ? 0 : batch;
            total += deleted;
        } while (deleted == batchSize);
        if (total > 0) {
            log.debug("Deleted {} expired idempotency keys", total);
        }
        return total;
    }
}
