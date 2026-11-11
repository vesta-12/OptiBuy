package kz.optibuy.shared.idempotency;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import tools.jackson.databind.json.JsonMapper;

/**
 * Plausible but wrong designs, each missing one guarantee of {@link Idempotency}. They exist only so that
 * {@code IdempotencyEffectivenessTests} can show that the checks fail on them; production code is not touched.
 */
public final class BrokenIdempotency {

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final TransactionTemplate separate;
    private final JsonMapper json;
    private final Idempotency real;
    private final IdempotencyStore store;

    public BrokenIdempotency(JdbcTemplate jdbc, PlatformTransactionManager transactions, JsonMapper json, Idempotency real) {
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(transactions);
        this.separate = new TransactionTemplate(transactions);
        this.separate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.json = json;
        this.real = real;
        this.store = new IdempotencyStore(jdbc);
    }

    /**
     * Looks for the key, runs the operation, and saves the key in another transaction that commits before the
     * operation's own. Two requests at once both find nothing and both run; a failure at commit leaves a saved
     * success for an operation that never happened.
     */
    public ResponseEntity<byte[]> separateCommit(IdempotentRequest request, Runnable authorize, Supplier<? extends ResponseEntity<?>> operation) {
        return transaction.execute(status -> {
            authorize.run();
            Optional<IdempotencyStore.Existing> existing = store.find(request);
            if (existing.isPresent()) {
                return existing.get().response().toResponse();
            }
            SavedResponse response = SavedResponse.of(operation.get(), json);
            separate.executeWithoutResult(inner -> {
                Instant now = Instant.now();
                jdbc.update("""
                        insert into idempotency_key (id, user_id, operation, idempotency_key, request_fingerprint,
                            response_status, response_location, response_body, created_at, expires_at)
                        values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) on conflict do nothing""",
                        UUID.randomUUID(), request.userId(), request.operation(), request.key().value(), request.fingerprint(),
                        response.status(), response.location(), response.body(), Timestamp.from(now),
                        Timestamp.from(now.plusSeconds(3600)));
            });
            return response.toResponse();
        });
    }

    /** Returns a saved response before any access check, then falls back to the real implementation. */
    public ResponseEntity<byte[]> replayWithoutAuthorization(IdempotentRequest request, Runnable authorize,
            Supplier<? extends ResponseEntity<?>> operation) {
        Optional<IdempotencyStore.Existing> existing = transaction.execute(status -> store.find(request));
        if (existing != null && existing.isPresent() && Arrays.equals(existing.get().fingerprint(), request.fingerprint())) {
            return existing.get().response().toResponse();
        }
        return real.execute(request, authorize, operation);
    }

    /** Replays whatever was saved under the key, whatever the request. */
    public ResponseEntity<byte[]> ignoringFingerprint(IdempotentRequest request, Runnable authorize,
            Supplier<? extends ResponseEntity<?>> operation) {
        Optional<IdempotencyStore.Existing> existing = transaction.execute(status -> {
            authorize.run();
            return store.find(request);
        });
        if (existing != null && existing.isPresent()) {
            return existing.get().response().toResponse();
        }
        return real.execute(request, authorize, operation);
    }
}
