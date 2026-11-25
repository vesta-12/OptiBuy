package kz.optibuy.analytics.service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import kz.optibuy.analytics.persistence.AnalyticsStore;
import kz.optibuy.catalog.OffersShown;
import kz.optibuy.catalog.SupplierProfileViewed;
import kz.optibuy.procurement.CartLineAdded;

/**
 * Writes the daily facts of a supplier when a cafe reads or puts something into the cart (D-40). It listens to the events of
 * {@code catalog} and {@code procurement}; neither knows this module.
 * <p>
 * <b>Never in the way.</b> The write happens after the commit of the reader (a rolled-back cart adds nothing), in a transaction
 * of its own (an {@code afterCommit} callback has no transaction of its own to write in: its connection has already ended
 * the work), and every failure is caught and written down as a warning. An event that arrives without a transaction (a read
 * outside one) is handled at once. One statement per fact, {@code on conflict do nothing}: the second read of the day is free.
 * Nothing here names a user.
 */
@Component
class DailyRecorder {

    private static final Logger log = LoggerFactory.getLogger(DailyRecorder.class);
    private static final ZoneId ALMATY = ZoneId.of("Asia/Almaty");

    private final AnalyticsStore store;
    private final TransactionTemplate ownTransaction;
    private final Clock clock;

    DailyRecorder(AnalyticsStore store, PlatformTransactionManager transactionManager, ObjectProvider<Clock> clock) {
        this.store = store;
        this.ownTransaction = new TransactionTemplate(transactionManager);
        this.ownTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = clock.getIfAvailable(Clock::systemUTC);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    void profileViewed(SupplierProfileViewed event) {
        write("profile view", () -> store.recordDaily(event.supplierId(), today(), event.cafeOrganizationId(),
                AnalyticsStore.KIND_PROFILE_VIEW, null));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    void offersShown(OffersShown event) {
        write("offer views", () -> store.recordOffersShown(today(), event.cafeOrganizationId(), event.offerIdsBySupplier()));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    void cartLineAdded(CartLineAdded event) {
        write("cart add", () -> store.recordDaily(event.supplierId(), today(), event.cafeOrganizationId(), AnalyticsStore.KIND_CART_ADD,
                event.offerId()));
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(ALMATY));
    }

    private void write(String what, Runnable work) {
        try {
            ownTransaction.executeWithoutResult(status -> work.run());
        } catch (RuntimeException failure) {
            log.warn("Analytics: a {} was not recorded ({})", what, failure.getClass().getSimpleName());
        }
    }
}
