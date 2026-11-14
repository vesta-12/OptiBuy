package kz.optibuy.shared.outbound;

import java.time.Duration;
import java.util.Objects;

import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings of {@code optibuy.outbound.*}; defaults are in {@code application.yml}, the values are decision
 * {@code D-23}. A missing or out-of-range value stops the start: a queue that fell back to "no encryption", "retry
 * forever" or "keep nothing" would hide the problem until the data is gone.
 *
 * @param keys the encryption keys, {@code id:base64,id:base64}, each 32 random bytes (AES-256); from the environment
 *        only ({@code OUTBOUND_KEYS}). Old keys stay listed while messages encrypted under them may still be sent
 * @param activeKey id of the key new messages are encrypted with ({@code OUTBOUND_ACTIVE_KEY})
 * @param defaultTtl how long a message may still be sent when the caller does not say
 * @param maxTtl the longest time to live a caller may ask for
 * @param mail e-mail over SMTP
 * @param sms SMS through an {@link SmsSender}
 * @param worker the background sender
 * @param retry repeated attempts after a temporary failure
 * @param cleanup deletion of finished messages
 */
@ConfigurationProperties("optibuy.outbound")
public record OutboundProperties(String keys, String activeKey, Duration defaultTtl, Duration maxTtl, Mail mail,
        Sms sms, Worker worker, Retry retry, Cleanup cleanup) {

    public OutboundProperties {
        // parsed here so that a bad key stops the start with a clear message; the parsed keys live in OutboundCipher
        OutboundKeys.parse(keys, activeKey);
        Objects.requireNonNull(defaultTtl, "optibuy.outbound.default-ttl");
        Objects.requireNonNull(maxTtl, "optibuy.outbound.max-ttl");
        between("optibuy.outbound.max-ttl", maxTtl, Duration.ofMinutes(1), Duration.ofDays(30));
        between("optibuy.outbound.default-ttl", defaultTtl, Duration.ofMinutes(1), maxTtl);
        Objects.requireNonNull(mail, "optibuy.outbound.mail");
        Objects.requireNonNull(sms, "optibuy.outbound.sms");
        Objects.requireNonNull(worker, "optibuy.outbound.worker");
        Objects.requireNonNull(retry, "optibuy.outbound.retry");
        Objects.requireNonNull(cleanup, "optibuy.outbound.cleanup");
        // a send is cut at 6 operation timeouts; the lease must outlast that twice, or a second worker sends again
        if (mail.enabled() && worker.lease().compareTo(mail.sendDeadline().multipliedBy(2)) < 0) {
            throw new IllegalArgumentException("optibuy.outbound.worker.lease must be at least 12 x "
                    + "optibuy.outbound.mail.operation-timeout: " + worker.lease() + " < 12 x " + mail.operationTimeout());
        }
    }

    boolean enabled(Channel channel) {
        return switch (channel) {
            case EMAIL -> mail.enabled();
            case SMS -> sms.enabled();
        };
    }

    /**
     * @param enabled {@code MAIL_ENABLED}; off by default because no mail service is chosen yet. On, the start needs
     *        {@code spring.mail.host} and {@link #from}
     * @param from the sender address
     * @param operationTimeout the limit of each network operation of SMTP: connecting, every read and every write.
     *        The whole conversation is cut at {@link #sendDeadline()}
     */
    public record Mail(boolean enabled, String from, Duration operationTimeout) {

        /** Six operation timeouts for the whole SMTP conversation; the lease must be at least twice that. */
        public Duration sendDeadline() {
            return operationTimeout.multipliedBy(6);
        }

        public Mail {
            Objects.requireNonNull(operationTimeout, "optibuy.outbound.mail.operation-timeout");
            between("optibuy.outbound.mail.operation-timeout", operationTimeout, Duration.ofSeconds(1), Duration.ofMinutes(1));
            if (enabled) {
                if (from == null || from.isBlank()) {
                    throw new IllegalArgumentException("optibuy.outbound.mail.from is required when mail is enabled (MAIL_FROM)");
                }
                try {
                    new InternetAddress(from, true).validate();
                } catch (AddressException e) {
                    throw new IllegalArgumentException("optibuy.outbound.mail.from is not a valid address");
                }
            }
        }
    }

    /** @param enabled {@code SMS_ENABLED}; off by default. On, the start needs an {@link SmsSender} bean */
    public record Sms(boolean enabled) {
    }

    /**
     * @param enabled whether this instance sends at all; the tests turn it off and drive the processor themselves
     * @param pollInterval pause between two looks at the queue when there was nothing to do
     * @param concurrency how many messages this instance sends at once; also how many it claims at once
     * @param lease how long a claim holds before another worker may take the message over. It must outlast a slow
     *        send: at least 12 SMTP operations
     */
    public record Worker(boolean enabled, Duration pollInterval, int concurrency, Duration lease) {

        public Worker {
            Objects.requireNonNull(pollInterval, "optibuy.outbound.worker.poll-interval");
            Objects.requireNonNull(lease, "optibuy.outbound.worker.lease");
            between("optibuy.outbound.worker.poll-interval", pollInterval, Duration.ofMillis(100), Duration.ofHours(1));
            between("optibuy.outbound.worker.lease", lease, Duration.ofSeconds(1), Duration.ofHours(1));
            if (concurrency < 1 || concurrency > 32) {
                throw new IllegalArgumentException("optibuy.outbound.worker.concurrency must be between 1 and 32: " + concurrency);
            }
        }
    }

    /**
     * Pause before retry {@code n} (after {@code n} failed attempts): {@code initialDelay × 2^(n-1)}, at most
     * {@code maxDelay}, then shifted by a random ±{@code jitter} share, and never shorter than what the provider
     * asked for in its Retry-After.
     *
     * @param maxAttempts attempts in all, the first one included
     */
    public record Retry(int maxAttempts, Duration initialDelay, Duration maxDelay, double jitter) {

        public Retry {
            Objects.requireNonNull(initialDelay, "optibuy.outbound.retry.initial-delay");
            Objects.requireNonNull(maxDelay, "optibuy.outbound.retry.max-delay");
            if (maxAttempts < 1 || maxAttempts > 100) {
                throw new IllegalArgumentException("optibuy.outbound.retry.max-attempts must be between 1 and 100: " + maxAttempts);
            }
            between("optibuy.outbound.retry.initial-delay", initialDelay, Duration.ofSeconds(1), Duration.ofHours(1));
            between("optibuy.outbound.retry.max-delay", maxDelay, initialDelay, Duration.ofDays(1));
            if (!(jitter >= 0 && jitter <= 0.5)) {
                throw new IllegalArgumentException("optibuy.outbound.retry.jitter must be between 0 and 0.5: " + jitter);
            }
        }
    }

    /**
     * @param retention how long a finished message (without its ciphertext) is kept for inspection
     */
    public record Cleanup(boolean enabled, Duration interval, Duration retention, int batchSize) {

        public Cleanup {
            Objects.requireNonNull(interval, "optibuy.outbound.cleanup.interval");
            Objects.requireNonNull(retention, "optibuy.outbound.cleanup.retention");
            between("optibuy.outbound.cleanup.interval", interval, Duration.ofSeconds(1), Duration.ofDays(1));
            between("optibuy.outbound.cleanup.retention", retention, Duration.ofHours(1), Duration.ofDays(3650));
            if (batchSize < 1 || batchSize > 10_000) {
                throw new IllegalArgumentException("optibuy.outbound.cleanup.batch-size must be between 1 and 10000: " + batchSize);
            }
        }
    }

    private static void between(String name, Duration value, Duration min, Duration max) {
        if (value.compareTo(min) < 0 || value.compareTo(max) > 0) {
            throw new IllegalArgumentException(name + " must be between " + min + " and " + max + ": " + value);
        }
    }

    /** The keys must never reach a log through the generated {@code toString}. */
    @Override
    public String toString() {
        return "OutboundProperties[keys=***, activeKey=" + activeKey + ", defaultTtl=" + defaultTtl + ", maxTtl=" + maxTtl
                + ", mail=" + mail + ", sms=" + sms + ", worker=" + worker + ", retry=" + retry + ", cleanup=" + cleanup + "]";
    }
}
