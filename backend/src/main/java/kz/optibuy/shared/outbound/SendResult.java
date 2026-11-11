package kz.optibuy.shared.outbound;

import java.time.Duration;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * What a provider said about one attempt. Codes are short {@code UPPER_SNAKE} words such as {@code TIMEOUT} or
 * {@code RECIPIENT_REJECTED}; they are stored and logged, so they never contain an address, a text or a token.
 */
public sealed interface SendResult {

    Pattern CODE = Pattern.compile("^[A-Z][A-Z0-9_]{0,31}$");

    /**
     * The provider took the message. That is all {@code SENT} means: it does not say the recipient got it.
     *
     * @param providerReference the provider's id of the message, if it gave one; stored for support requests
     */
    record Accepted(String providerReference) implements SendResult {
    }

    /**
     * It may work later: timeout, connection lost, provider busy (429, 5xx, SMTP 4xx), or a configuration problem
     * an operator can fix. Retried within the attempts and the time to live of the message.
     *
     * @param retryAfter how long the provider asked to wait, or {@code null}
     */
    record Retry(String code, Duration retryAfter) implements SendResult {

        public Retry {
            check(code);
            if (retryAfter != null && retryAfter.isNegative()) {
                retryAfter = null;
            }
        }
    }

    /** It will never work: the recipient or the message is refused for good. Not retried. */
    record Reject(String code) implements SendResult {

        public Reject {
            check(code);
        }
    }

    private static void check(String code) {
        Objects.requireNonNull(code, "code");
        if (!CODE.matcher(code).matches()) {
            throw new IllegalArgumentException("bad result code '" + code + "'");
        }
    }
}
