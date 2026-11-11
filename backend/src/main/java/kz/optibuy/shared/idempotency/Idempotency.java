package kz.optibuy.shared.idempotency;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import jakarta.persistence.EntityManager;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import kz.optibuy.shared.api.ApiException;
import kz.optibuy.shared.api.ErrorCodes;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs an operation that must not happen twice for one {@code Idempotency-Key} (rules {@code G-11}, details in
 * {@code docs/development/tasks/B0-07.md}).
 * <p>
 * Everything happens in one transaction that this class opens: the access check, the claim of the key, the
 * operation and its saved response. If anything fails, the whole transaction rolls back, the key included, so
 * a failed attempt never looks like a success and the next attempt runs normally. Correctness rests on
 * PostgreSQL alone (the unique key and {@code INSERT … ON CONFLICT DO NOTHING}), not on this JVM, so it holds
 * with several instances of the application.
 * <p>
 * A controller uses it like this:
 * <pre>{@code
 * return idempotency.execute(IdempotentRequest.from(http, user.id(), "procurement.checkout"),
 *         () -> access.require(orgId, user.id(), Permission.CHECKOUT),
 *         () -> ResponseEntity.status(HttpStatus.CREATED).body(checkout.run(orgId, cartId, body)));
 * }</pre>
 */
@Service
@EnableConfigurationProperties(IdempotencyProperties.class)
public class Idempotency {

    /** A claim that waited for another transaction past the limit, or lost a deadlock. */
    private static final String LOCK_NOT_AVAILABLE = "55P03";
    private static final String DEADLOCK_DETECTED = "40P01";
    /** A key that vanished between the insert and the read: deleted as expired by a concurrent request. */
    private static final int CLAIM_ATTEMPTS = 3;

    private final IdempotencyStore store;
    private final IdempotencyProperties properties;
    private final JsonMapper json;
    private final Clock clock;
    private final TransactionTemplate transaction;
    private final EntityManager entityManager;

    Idempotency(IdempotencyStore store, IdempotencyProperties properties, JsonMapper json,
            PlatformTransactionManager transactionManager, ObjectProvider<Clock> clock, EntityManager entityManager) {
        this.store = store;
        this.entityManager = entityManager;
        this.properties = properties;
        this.json = json;
        this.clock = clock.getIfAvailable(Clock::systemUTC);
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        // A request that waited for the key reads it with the next statement, which must see the other
        // transaction's commit. Under REPEATABLE READ the insert would fail with a serialization error instead.
        template.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.transaction = template;
    }

    /**
     * Runs the operation once for this key, or returns the response saved the first time.
     *
     * @param authorize the access check of the operation, for example {@code OrganizationAccess.require}: membership
     *        and permission only. It runs before the key is looked up, and again once the key is settled (before the
     *        operation, or before a saved response is returned), so a user who lost access while waiting gets the same
     *        error as without a key. A check of the state of the data (the
     *        cart is still a draft, the import is not published yet) belongs in {@code operation}: here it would
     *        refuse every retry after the first success. Pass {@code () -> {}} only for an operation that has no
     *        access rule beyond being logged in
     * @param operation the change itself. It joins this transaction ({@code @Transactional} services do so by
     *        default) and must not open its own with {@code REQUIRES_NEW}, which would commit apart from the key. It
     *        writes to the database before it returns ({@code saveAndFlush}), because the response is saved before
     *        the commit. It returns a success; a failure is thrown, which rolls everything back and saves nothing
     * @return the response to send: the first one, or the saved one, byte for byte
     * @throws ApiException 422 {@code IDEMPOTENCY_KEY_REUSED} if the key was used for a different request;
     *         409 {@code CONCURRENT_MODIFICATION} if the same request is still running elsewhere after the
     *         waiting limit; anything {@code authorize} or {@code operation} throws
     * @throws IllegalStateException if called inside a transaction: the key must commit with the operation and
     *         nothing else, and a lock timeout must be able to roll back the whole transaction
     */
    public ResponseEntity<byte[]> execute(IdempotentRequest request, Runnable authorize,
            Supplier<? extends ResponseEntity<?>> operation) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(authorize, "authorize");
        Objects.requireNonNull(operation, "operation");
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("An idempotent operation opens its own transaction; call it outside one");
        }
        try {
            return transaction.execute(status -> attempt(request, authorize, operation));
        } catch (ClaimNotAvailable e) {
            // the transaction is already rolled back: PostgreSQL does not let an aborted one go on
            throw ApiException.conflict(ErrorCodes.CONCURRENT_MODIFICATION,
                    "The same request is still being processed").withMessage("CONCURRENT_MODIFICATION.inProgress");
        }
    }

    private ResponseEntity<byte[]> attempt(IdempotentRequest request, Runnable authorize,
            Supplier<? extends ResponseEntity<?>> operation) {
        authorize.run();
        // one limit for the whole request, however many lock waits it takes
        long deadline = System.nanoTime() + properties.waitTimeout().toNanos();
        for (int attempt = 0; attempt < CLAIM_ATTEMPTS; attempt++) {
            Instant now = clock.instant();
            UUID id = UUID.randomUUID();
            if (claim(id, request, now, deadline)) {
                // The claim may have waited for a transaction that then rolled back, and access may have been taken
                // away meanwhile: check it again before the operation runs. A write of the first check, which it should
                // not make, is flushed rather than dropped; then the context is emptied so the check reads anew.
                entityManager.flush();
                entityManager.clear();
                authorize.run();
                SavedResponse response = SavedResponse.of(operation.get(), json);
                store.saveResponse(id, response);
                return response.toResponse();
            }
            Optional<IdempotencyStore.Existing> existing = store.find(request);
            if (existing.isPresent()) {
                if (!Arrays.equals(existing.get().fingerprint(), request.fingerprint())) {
                    throw ApiException.idempotencyKeyReused();
                }
                // Access may have been taken away while this request waited. Entities the first check loaded are
                // dropped, so that the second one reads the database again; a stray write is flushed, not dropped.
                entityManager.flush();
                entityManager.clear();
                authorize.run();
                return existing.get().response().toResponse();
            }
        }
        throw new ClaimNotAvailable(null);
    }

    /**
     * Waits for a concurrent transaction that holds the same key, until the deadline. PostgreSQL starts
     * {@code lock_timeout} anew for every wait, so each statement gets only the time that is left.
     */
    private boolean claim(UUID id, IdempotentRequest request, Instant now, long deadline) {
        String previous = store.setLockTimeout(remaining(deadline));
        try {
            store.deleteExpired(request, now);
            store.setLockTimeout(remaining(deadline));
            boolean claimed = store.claim(id, request, now, now.plus(properties.retention()));
            // the operation itself waits for its own locks as the application configures it
            store.setLockTimeout(previous);
            return claimed;
        } catch (DataAccessException e) {
            String state = sqlState(e);
            if (LOCK_NOT_AVAILABLE.equals(state) || DEADLOCK_DETECTED.equals(state)) {
                throw new ClaimNotAvailable(e);
            }
            throw e;
        }
    }

    /** The time left until the deadline, at least a millisecond: a {@code lock_timeout} of 0 would mean no limit. */
    private static Duration remaining(long deadline) {
        long left = deadline - System.nanoTime();
        if (left < 1_000_000) {
            throw new ClaimNotAvailable(null);
        }
        return Duration.ofNanos(left);
    }

    private static String sqlState(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && sql.getSQLState() != null) {
                return sql.getSQLState();
            }
        }
        return null;
    }

    /** Thrown inside the transaction so that it rolls back, then turned into a 409 outside it. */
    private static final class ClaimNotAvailable extends RuntimeException {

        ClaimNotAvailable(Throwable cause) {
            super("The idempotency key is held by another transaction", cause, false, false);
        }
    }
}
