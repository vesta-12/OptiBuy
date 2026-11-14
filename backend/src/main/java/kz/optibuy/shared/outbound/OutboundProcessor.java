package kz.optibuy.shared.outbound;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import kz.optibuy.shared.logging.LogContext;
import kz.optibuy.shared.logging.RequestIds;

/**
 * One step of the worker for one message, in three parts: the claim (a short transaction in {@link OutboundStore}),
 * the send (no transaction, no connection held, no lock), the result (one fenced statement). The worker calls it
 * on its threads; the tests call it directly, with their own senders.
 * <p>
 * Logs carry the message id, channel, category, attempt and result code, never the recipient, subject, body or a
 * provider's credentials. Exceptions of a sender are logged by class name only: their text may quote the address.
 */
@Component
class OutboundProcessor {

    static final String STALE = "STALE";
    /** MDC key of the message an attempt is about. */
    static final String MESSAGE_ID = "optibuy.outbound.message_id";
    /** Results an operator has to act on: logged as errors (audit F6). */
    static final Set<String> OPERATOR_CODES = Set.of("PROVIDER_AUTH", "PROVIDER_CONFIG", "CHANNEL_DISABLED", "UNREADABLE");
    private static final Logger log = LoggerFactory.getLogger(OutboundProcessor.class);

    private final OutboundProperties properties;
    private final OutboundCipher cipher;
    private final OutboundStore store;
    private final RetryPolicy retryPolicy;
    private final EmailSender email;
    private final SmsSender sms;
    private final OutboundMetrics metrics;

    @Autowired
    OutboundProcessor(OutboundProperties properties, OutboundCipher cipher, OutboundStore store,
            ObjectProvider<EmailSender> email, ObjectProvider<SmsSender> sms, OutboundMetrics metrics) {
        this(properties, cipher, store, new RetryPolicy(properties.retry()), email.getIfUnique(), sms.getIfUnique(),
                metrics);
    }

    OutboundProcessor(OutboundProperties properties, OutboundCipher cipher, OutboundStore store, RetryPolicy retryPolicy,
            EmailSender email, SmsSender sms) {
        this(properties, cipher, store, retryPolicy, email, sms, OutboundMetrics.NONE);
    }

    OutboundProcessor(OutboundProperties properties, OutboundCipher cipher, OutboundStore store, RetryPolicy retryPolicy,
            EmailSender email, SmsSender sms, OutboundMetrics metrics) {
        this.metrics = metrics;
        this.properties = properties;
        this.cipher = cipher;
        this.store = store;
        this.retryPolicy = retryPolicy;
        this.email = email;
        this.sms = sms;
        // a channel that is on but cannot send would fill the queue with messages that only ever fail
        if (properties.mail().enabled() && email == null) {
            throw new IllegalStateException("MAIL_ENABLED=true needs SMTP: set spring.mail.host (SPRING_MAIL_HOST)");
        }
        if (properties.sms().enabled() && sms == null) {
            throw new IllegalStateException("SMS_ENABLED=true needs an SmsSender; no SMS provider is integrated yet");
        }
    }

    /** Claims messages of the channels this instance can send only (audit F5): the others wait for one that can. */
    List<ClaimedMessage> claim(int limit) {
        Set<Channel> enabled = EnumSet.noneOf(Channel.class);
        for (Channel channel : Channel.values()) {
            if (properties.enabled(channel)) {
                enabled.add(channel);
            }
        }
        return store.claim(limit, properties.worker().lease(), enabled);
    }

    /** Gives a claimed message back without an attempt (the worker is stopping). */
    void release(ClaimedMessage message) {
        if (!store.release(message)) {
            log.warn("outbound message {}: not released, the lease was taken over", message.id());
        }
    }

    /**
     * Every log line of the attempt carries {@code optibuy.outbound.message_id} and, if a request queued the message,
     * that request's {@code http.request.id} (B0-10): searching the logs for a request id shows what it sent later.
     *
     * @return the status the message ended in, or {@link #STALE} if its lease had been taken over
     */
    String deliver(ClaimedMessage message) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("a message is sent outside any transaction");
        }
        Map<String, String> fields = new HashMap<>();
        fields.put(MESSAGE_ID, message.id().toString());
        fields.put(RequestIds.MDC_KEY, message.requestId());
        try (LogContext.Scope ignored = LogContext.with(fields)) {
            return attempt(message);
        }
    }

    private String attempt(ClaimedMessage message) {
        Payload payload;
        try {
            payload = Payload.decode(cipher.open(message.id(), message.channel(), message.keyId(), message.ciphertext()));
        } catch (UnreadableMessageException e) {
            log.error("outbound message {} cannot be read ({}); it fails without being sent", message.id(), e.getMessage());
            return record(message, new SendResult.Reject("UNREADABLE"));
        }
        return record(message, send(message, payload));
    }

    private SendResult send(ClaimedMessage message, Payload payload) {
        if (!properties.enabled(message.channel())) {
            // defensive: claim() only hands out messages of enabled channels and the properties are fixed at start, so
            // this cannot happen today; if it ever does, wait within the attempts rather than send through a dead channel
            return new SendResult.Retry("CHANNEL_DISABLED", null);
        }
        try {
            SendResult result = switch (message.channel()) {
                case EMAIL -> email.send(new EmailSender.Email(message.id(), payload.recipient(), payload.subject(),
                        payload.body(), message.language()));
                case SMS -> sms.send(new SmsSender.Sms(message.id(), payload.recipient(), payload.body(), message.language()));
            };
            return Objects.requireNonNullElseGet(result, () -> new SendResult.Retry("SENDER_ERROR", null));
        } catch (RuntimeException e) {
            log.warn("outbound message {}: the {} sender threw {}", message.id(), message.channel(), e.getClass().getName());
            return new SendResult.Retry("SENDER_ERROR", null);
        }
    }

    private String record(ClaimedMessage message, SendResult result) {
        String status = switch (result) {
            case SendResult.Accepted accepted -> store.markSent(message, reference(accepted.providerReference()))
                    ? OutboundStore.SENT : null;
            case SendResult.Reject reject -> store.reject(message, reject.code()) ? OutboundStore.FAILED : null;
            case SendResult.Retry retry -> store.retry(message, retry.code(),
                    retryPolicy.delayAfter(message.attempt(), retry.retryAfter()));
        };
        String code = switch (result) {
            case SendResult.Accepted accepted -> "ACCEPTED";
            case SendResult.Reject reject -> reject.code();
            case SendResult.Retry retry -> retry.code();
        };
        metrics.attempted(message.channel(), status == null ? STALE : status);
        if (status == null) {
            log.warn("outbound message {} attempt {}: result {} dropped, the lease was taken over", message.id(),
                    message.attempt(), code);
            return STALE;
        }
        if (OPERATOR_CODES.contains(code)) {
            log.error("outbound message {} channel={} category={} attempt {}/{}: {} -> {} (configuration or key problem)",
                    message.id(), message.channel(), message.category(), message.attempt(), message.maxAttempts(), code, status);
        } else {
            log.info("outbound message {} channel={} category={} attempt {}/{}: {} -> {}", message.id(), message.channel(),
                    message.category(), message.attempt(), message.maxAttempts(), code, status);
        }
        return status;
    }

    /** A provider's id is stored and may be logged: printable ASCII only, at most 200 characters. */
    static String reference(String value) {
        if (value == null || value.isEmpty() || value.length() > 200
                || !value.chars().allMatch(c -> c > 0x20 && c < 0x7f)) {
            return null;
        }
        return value;
    }
}
