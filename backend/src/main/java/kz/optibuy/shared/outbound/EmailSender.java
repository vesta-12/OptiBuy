package kz.optibuy.shared.outbound;

import java.util.Locale;
import java.util.UUID;

/**
 * Hands one e-mail to a provider. Called by the worker outside any transaction.
 * <p>
 * Contract for an implementation: finish well within {@code optibuy.outbound.worker.lease} (after that another
 * worker may send the same message again); answer with a {@link SendResult} rather than throwing (a thrown
 * exception counts as {@code SENDER_ERROR} and is retried); pass {@link Email#messageId} to the provider as its
 * idempotency key or message id where it has one; never log the recipient, subject, body or credentials.
 */
public interface EmailSender {

    SendResult send(Email email);

    /**
     * @param messageId the same on every attempt of one message
     */
    record Email(UUID messageId, String to, String subject, String body, Locale language) {

        @Override
        public String toString() {
            return "Email[messageId=" + messageId + ", language=" + language.getLanguage() + ", to=***, subject=***, body=***]";
        }
    }
}
