package kz.optibuy.shared.idempotency;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * SQL of the {@code idempotency_key} table. Every method runs in the caller's transaction: JDBC shares the
 * connection of the JPA transaction, so a claimed key commits or rolls back with the operation.
 */
@Repository
class IdempotencyStore {

    private final JdbcTemplate jdbc;

    IdempotencyStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** A row of another transaction that has committed. */
    record Existing(byte[] fingerprint, SavedResponse response) {
    }

    /** Sets {@code lock_timeout} until the end of the current transaction and returns the previous value. */
    String setLockTimeout(Duration timeout) {
        String previous = jdbc.queryForObject("select current_setting('lock_timeout')", String.class);
        setLockTimeout(timeout.toMillis() + "ms");
        return previous;
    }

    void setLockTimeout(String value) {
        jdbc.queryForObject("select set_config('lock_timeout', ?, true)", String.class, value);
    }

    /** An expired key is forgotten even if the cleanup has not reached it yet. */
    void deleteExpired(IdempotentRequest request, Instant now) {
        jdbc.update("""
                delete from idempotency_key
                where user_id = ? and operation = ? and idempotency_key = ? and expires_at <= ?""",
                request.userId(), request.operation(), request.key().value(), Timestamp.from(now));
    }

    /**
     * Inserts the key. When another transaction has inserted the same key and not finished, PostgreSQL waits for
     * it: if it commits, nothing is inserted; if it rolls back, this insert goes through. A plain insert would
     * end with a unique violation instead, and that aborts the whole transaction.
     *
     * @return {@code true} if this transaction now owns the key
     */
    boolean claim(UUID id, IdempotentRequest request, Instant now, Instant expiresAt) {
        return jdbc.update("""
                insert into idempotency_key (id, user_id, operation, idempotency_key, request_fingerprint, created_at, expires_at)
                values (?, ?, ?, ?, ?, ?, ?)
                on conflict (user_id, operation, idempotency_key) do nothing""",
                id, request.userId(), request.operation(), request.key().value(), request.fingerprint(),
                Timestamp.from(now), Timestamp.from(expiresAt)) == 1;
    }

    Optional<Existing> find(IdempotentRequest request) {
        List<Existing> rows = jdbc.query("""
                select request_fingerprint, response_status, response_location, response_body
                from idempotency_key where user_id = ? and operation = ? and idempotency_key = ?""",
                (row, number) -> {
                    int status = row.getInt("response_status");
                    if (row.wasNull()) {
                        // a row of another transaction is visible only after its commit, and the trigger of V003
                        // does not let a row commit without a response
                        throw new IllegalStateException("A committed idempotency key has no response");
                    }
                    return new Existing(row.getBytes("request_fingerprint"),
                            new SavedResponse(status, row.getString("response_location"), row.getString("response_body")));
                },
                request.userId(), request.operation(), request.key().value());
        return rows.stream().findFirst();
    }

    void saveResponse(UUID id, SavedResponse response) {
        int updated = jdbc.update("""
                update idempotency_key set response_status = ?, response_location = ?, response_body = ? where id = ?""",
                response.status(), response.location(), response.body(), id);
        if (updated != 1) {
            throw new IllegalStateException("The claimed idempotency key is gone");
        }
    }

    /**
     * Deletes up to {@code limit} expired rows. A row another transaction holds is skipped, not waited for, and
     * a row that is not committed yet is not visible here at all.
     */
    int deleteExpiredBatch(Instant now, int limit) {
        return jdbc.update("""
                delete from idempotency_key where id in (
                    select id from idempotency_key where expires_at <= ?
                    order by expires_at limit ? for update skip locked)""",
                Timestamp.from(now), limit);
    }
}
