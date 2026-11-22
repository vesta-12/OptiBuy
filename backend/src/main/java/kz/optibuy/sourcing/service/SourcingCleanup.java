package kz.optibuy.sourcing.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import kz.optibuy.sourcing.persistence.SourcingStore;

/**
 * Deletes what the retention of D-36 says: requests (with their candidates) older than {@code optibuy.sourcing.retention} and
 * finished invitations older than 30 days. The list of invited contacts is never touched: it is what keeps a supplier from
 * being invited twice.
 */
public final class SourcingCleanup {

    static final Duration NOTICE_RETENTION = Duration.ofDays(30);
    private static final Logger log = LoggerFactory.getLogger(SourcingCleanup.class);

    private final SourcingStore store;
    private final SourcingProperties properties;
    private final Clock clock;

    SourcingCleanup(SourcingStore store, SourcingProperties properties, Clock clock) {
        this.store = store;
        this.properties = properties;
        this.clock = clock;
    }

    public void run() {
        run(clock.instant());
    }

    public void run(Instant now) {
        int requests = store.deleteRequestsBefore(now.minus(properties.retention()));
        int notices = store.deleteFinishedNoticesBefore(now.minus(NOTICE_RETENTION));
        if (requests > 0 || notices > 0) {
            log.info("Sourcing cleanup: requests={} notices={}", requests, notices);
        }
    }
}
