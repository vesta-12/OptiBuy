package kz.optibuy.analytics.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import kz.optibuy.analytics.persistence.AnalyticsStore;

/**
 * Deletes what the retention of D-40 says: events and ratings older than {@code optibuy.analytics.event-retention} (400 days),
 * the pseudonyms that have nothing left, and the active time of cafes and the daily facts of suppliers older than
 * {@code optibuy.analytics.activity-retention} (3 years).
 */
public final class AnalyticsCleanup {

    private static final Logger log = LoggerFactory.getLogger(AnalyticsCleanup.class);
    private static final ZoneId ALMATY = ZoneId.of("Asia/Almaty");

    private final AnalyticsStore store;
    private final AnalyticsProperties properties;
    private final Clock clock;

    AnalyticsCleanup(AnalyticsStore store, AnalyticsProperties properties, Clock clock) {
        this.store = store;
        this.properties = properties;
        this.clock = clock;
    }

    public void run() {
        run(clock.instant());
    }

    public void run(Instant now) {
        Instant eventLimit = now.minus(properties.eventRetention());
        int events = store.deleteEventsBefore(eventLimit);
        int ratings = store.deleteRatingsBefore(eventLimit);
        int subjects = store.deleteEmptySubjectsBefore(eventLimit);
        LocalDate activityLimit = now.minus(properties.activityRetention()).atZone(ALMATY).toLocalDate();
        int activity = store.deleteActivityBefore(activityLimit);
        int daily = store.deleteDailyBefore(activityLimit);
        if (events + ratings + subjects + activity + daily > 0) {
            log.info("Analytics cleanup: events={} ratings={} subjects={} activity={} daily={}", events, ratings, subjects, activity, daily);
        }
    }
}
