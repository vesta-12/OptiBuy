package kz.optibuy.shared.outbound;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Deletes finished messages ({@code SENT}, {@code FAILED}, {@code EXPIRED}) older than
 * {@code optibuy.outbound.cleanup.retention}, in batches. Their ciphertext is already gone; what is deleted is the
 * record that a message of some category was or was not sent. Waiting and claimed messages are never touched.
 */
@Component
class OutboundCleanup {

    private static final Logger log = LoggerFactory.getLogger(OutboundCleanup.class);

    private final OutboundStore store;
    private final OutboundProperties.Cleanup settings;

    OutboundCleanup(OutboundStore store, OutboundProperties properties) {
        this.store = store;
        this.settings = properties.cleanup();
    }

    /** @return how many messages were deleted */
    int removeFinished() {
        int total = 0;
        int deleted;
        do {
            deleted = store.deleteFinished(settings.retention(), settings.batchSize());
            total += deleted;
        } while (deleted == settings.batchSize());
        if (total > 0) {
            log.info("outbound cleanup deleted {} finished messages", total);
        }
        return total;
    }
}
