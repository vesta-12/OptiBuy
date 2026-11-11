package kz.optibuy.shared.ratelimit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Deletes counters of ended windows. A row is deleted only after its window is over by the clock of the database,
 * the same clock that chooses the window of a request, so the counter of a running window is never touched.
 * Each batch is its own short transaction; a row a request holds is skipped ({@code SKIP LOCKED}), so the cleanup
 * neither waits for requests nor makes them wait, and several instances may run it at once. The schedule is in
 * {@link RateLimitCleanupSchedule}.
 */
@Component
public class RateLimitCleanup {

    private static final Logger log = LoggerFactory.getLogger(RateLimitCleanup.class);

    private final JdbcTemplate jdbc;
    private final RateLimitProperties properties;
    private final TransactionTemplate transaction;

    RateLimitCleanup(JdbcTemplate jdbc, RateLimitProperties properties, PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.properties = properties;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    /**
     * Deletes the counters with {@code expires_at <= now()}, batch after batch, until a batch comes back short.
     *
     * @return the number of deleted counters
     */
    public int removeExpired() {
        int batchSize = properties.cleanup().batchSize();
        int total = 0;
        int deleted;
        do {
            Integer batch = transaction.execute(status -> jdbc.update("""
                    delete from rate_limit_counter where (policy, subject, window_start) in (
                        select policy, subject, window_start from rate_limit_counter
                        where expires_at <= statement_timestamp()
                        order by expires_at limit ? for update skip locked)""", batchSize));
            deleted = batch == null ? 0 : batch;
            total += deleted;
        } while (deleted == batchSize);
        if (total > 0) {
            log.debug("Deleted {} ended rate limit windows", total);
        }
        return total;
    }
}
