package kz.optibuy.shared.outbound;

import java.time.Duration;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import kz.optibuy.shared.logging.RequestIds;

/**
 * Puts an e-mail or SMS in the queue as part of the caller's transaction (details: {@code tasks/B0-09.md}).
 * <pre>{@code
 * @Transactional
 * public void invite(...) {
 *     invitations.save(invitation);
 *     outbound.enqueue(OutboundMessage.email(to, subject, body, language, "invitation", Duration.ofDays(1)));
 * }
 * }</pre>
 * The message is a row written in that transaction: it exists if and only if the business change commits, and a
 * worker sends it only after the commit, outside any transaction. A replayed idempotent request ({@code B0-07}) does
 * not run the operation again, so it does not queue a second copy.
 * <p>
 * Delivery is at least once: a worker that dies after the provider took the message but before recording it makes
 * another worker send it again. See {@code SENT} in {@code V005__outbound_message.sql}.
 */
@Component
public class OutboundMessages {

    private static final Logger log = LoggerFactory.getLogger(OutboundMessages.class);

    private final OutboundProperties properties;
    private final OutboundCipher cipher;
    private final OutboundStore store;

    OutboundMessages(OutboundProperties properties, OutboundCipher cipher, OutboundStore store) {
        this.properties = properties;
        this.cipher = cipher;
        this.store = store;
    }

    /** Whether messages of this channel can be queued here; a caller with nothing else to offer answers {@code PROVIDER_DISABLED}. */
    public boolean enabled(Channel channel) {
        return properties.enabled(channel);
    }

    /**
     * @return the id of the queued message, the same on every attempt
     * @throws IllegalStateException outside a read-write transaction: the message must commit with the operation
     * @throws ChannelDisabledException if the channel is off; nothing is queued, and the caller's transaction should
     *         roll back rather than pretend the message went out
     * @throws IllegalArgumentException if the time to live is longer than {@code optibuy.outbound.max-ttl}
     */
    public UUID enqueue(OutboundMessage message) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("enqueue must run inside the business transaction");
        }
        if (TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new IllegalStateException("enqueue cannot run in a read-only transaction");
        }
        if (!enabled(message.channel())) {
            throw new ChannelDisabledException(message.channel());
        }
        Duration ttl = message.timeToLive() == null ? properties.defaultTtl() : message.timeToLive();
        if (ttl.compareTo(properties.maxTtl()) > 0) {
            throw new IllegalArgumentException("timeToLive " + ttl + " exceeds optibuy.outbound.max-ttl " + properties.maxTtl());
        }
        UUID id = UUID.randomUUID();
        byte[] plaintext = new Payload(message.recipient(), message.subject(), message.body()).encode();
        OutboundCipher.Sealed sealed = cipher.seal(id, message.channel(), plaintext);
        // B0-10: the worker logs each attempt under this id; a stored value must fit the column's check
        String requestId = RequestIds.current().filter(RequestIds::isValid).orElse(null);
        store.insert(id, message.channel(), message.category(), message.language(), sealed,
                properties.retry().maxAttempts(), ttl, requestId);
        log.debug("outbound message {} queued: channel={} category={}", id, message.channel(), message.category());
        return id;
    }
}
