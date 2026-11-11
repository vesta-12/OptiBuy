package kz.optibuy.shared.outbound;

import java.util.Locale;
import java.util.UUID;

/**
 * Hands one SMS to a provider. No provider is chosen yet ({@code D-23}): the application has no implementation,
 * so with {@code SMS_ENABLED=true} it refuses to start, and SMS stays off until a real gateway is added.
 * <p>
 * The contract of {@link EmailSender} applies: finish within the lease, answer rather than throw, pass
 * {@link Sms#messageId} to the provider as its idempotency key if it has one (that is what turns a repeated attempt
 * into one SMS), turn HTTP 429 and 5xx into {@link SendResult.Retry} with the provider's Retry-After, never log the
 * number, text or credentials.
 */
public interface SmsSender {

    SendResult send(Sms sms);

    /**
     * @param messageId the same on every attempt of one message
     * @param to E.164 number
     */
    record Sms(UUID messageId, String to, String body, Locale language) {

        @Override
        public String toString() {
            return "Sms[messageId=" + messageId + ", language=" + language.getLanguage() + ", to=***, body=***]";
        }
    }
}
