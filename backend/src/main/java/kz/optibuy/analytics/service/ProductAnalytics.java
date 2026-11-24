package kz.optibuy.analytics.service;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import kz.optibuy.analytics.persistence.AnalyticsStore;
import kz.optibuy.analytics.persistence.AnalyticsStore.EventRow;
import kz.optibuy.shared.api.FieldValidationException;
import kz.optibuy.shared.ratelimit.RateLimiter;

import tools.jackson.databind.JsonNode;

/**
 * The pseudonymous analytics of the product and the rating of the app (D-40). Everything here is for the team: a user sends
 * events and a rating, and never reads them back.
 * <p>
 * <b>The pseudonym.</b> The person is {@code analytics_subject}, found by {@code key = HMAC-SHA256(secret, userId)}, made on the
 * first send (two first sends at once end with one subject). Events and ratings hold the subject and what the page says about
 * itself: no user, no organization, no branch, no address, no device. The request log of these routes does not name the user either
 * ({@code shared.logging.UserlessRoutes}).
 * <p>
 * <b>Order of the work.</b> The secret is there (else {@code 503 ANALYTICS_UNAVAILABLE}); the shape of the request (else
 * {@code 400}); the pseudonym; the rate limit of the pseudonym; only then the events, each judged on its own. This class opens
 * its transactions itself, because the rate limit must be taken outside of any.
 */
@Service
public class ProductAnalytics {

    public static final String BATCH_POLICY = "analytics-batch-subject";
    public static final String RATING_POLICY = "analytics-rating-subject";
    static final int MAX_EVENTS = 500;
    static final int MAX_COMMENT = 1000;

    /** {@code 202} of the batch: how many events were stored and how many were dropped for not following the schema. */
    public record BatchResult(int accepted, int rejected) {
    }

    public enum AppRating { BAD, OK, GOOD }

    public enum RatingContext { CHECKOUT }

    private final AnalyticsProperties properties;
    private final SubjectKeys keys;
    private final AnalyticsStore store;
    private final RateLimiter limiter;
    private final RateLimiter.Policy batchLimit;
    private final RateLimiter.Policy ratingLimit;
    private final TransactionTemplate transaction;
    private final Clock clock;

    ProductAnalytics(AnalyticsProperties properties, AnalyticsStore store, RateLimiter limiter,
            PlatformTransactionManager transactionManager, ObjectProvider<Clock> clock) {
        this.properties = properties;
        this.keys = properties.configured() ? new SubjectKeys(properties.subjectSecret()) : null;
        this.store = store;
        this.limiter = limiter;
        this.batchLimit = limiter.policy(BATCH_POLICY);
        this.ratingLimit = limiter.policy(RATING_POLICY);
        this.transaction = new TransactionTemplate(transactionManager);
        this.clock = clock.getIfAvailable(Clock::systemUTC);
    }

    /**
     * @param body {@code {events: [...]}}
     * @throws kz.optibuy.shared.api.ApiException 503 {@code ANALYTICS_UNAVAILABLE} without the secret, 429 {@code RATE_LIMITED}
     * @throws FieldValidationException 400 when {@code events} is not an array, is empty or has more than 500 events
     */
    public BatchResult record(UUID userId, JsonNode body) {
        requireConfigured();
        JsonNode events = body == null ? null : body.path("events");
        if (events == null || !events.isArray() || events.isEmpty() || events.size() > MAX_EVENTS) {
            throw new FieldValidationException("events", "VALIDATION.eventsRange");
        }
        UUID subject = subjectOf(userId);
        limiter.acquire(batchLimit.subject(subject.toString()));

        List<EventRow> accepted = new ArrayList<>();
        for (JsonNode event : events) {
            Optional<EventRow> row = EventValidator.validate(event);
            row.ifPresent(accepted::add);
        }
        if (!accepted.isEmpty()) {
            transaction.executeWithoutResult(status -> store.insertEvents(subject, accepted));
        }
        return new BatchResult(accepted.size(), events.size() - accepted.size());
    }

    /**
     * @param comment up to 1000 characters after trimming; blank is none
     * @throws kz.optibuy.shared.api.ApiException 503 {@code ANALYTICS_UNAVAILABLE} without the secret, 429 {@code RATE_LIMITED}
     * @throws FieldValidationException 400 for a comment that is too long
     */
    public void rate(UUID userId, AppRating rating, String comment, RatingContext context) {
        requireConfigured();
        String text = comment == null || comment.isBlank() ? null : comment.strip();
        if (text != null && text.length() > MAX_COMMENT) {
            throw new FieldValidationException("comment", "VALIDATION.tooLong");
        }
        UUID subject = subjectOf(userId);
        limiter.acquire(ratingLimit.subject(subject.toString()));
        Instant at = clock.instant().truncatedTo(ChronoUnit.MINUTES);
        transaction.executeWithoutResult(status -> store.insertRating(subject, rating.name(), text, context.name(), at));
    }

    private void requireConfigured() {
        if (!properties.configured()) {
            throw AnalyticsErrors.unavailable();
        }
    }

    /** The pseudonym of the user, made on the first call. */
    UUID subjectOf(UUID userId) {
        byte[] key = keys.keyOf(userId);
        Optional<UUID> known = store.findSubject(key);
        if (known.isPresent()) {
            return known.get();
        }
        // the day, not the moment: when the pseudonym was made is no more precise than it has to be
        Instant today = clock.instant().truncatedTo(ChronoUnit.DAYS);
        return transaction.execute(status -> store.createSubject(key, today));
    }
}
