package kz.optibuy.shared.outbound;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.Set;

import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;

import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailException;
import org.springframework.mail.MailParseException;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;

/**
 * E-mail over SMTP ({@code D-23}: the plan's {@code JavaMailSender}; locally Mailpit). No mail service is chosen, so
 * it is on only with {@code MAIL_ENABLED=true} and {@code spring.mail.host}.
 * <p>
 * Every SMTP network operation (connect, each read, each write) is limited to
 * {@code optibuy.outbound.mail.operation-timeout}. The {@code Message-ID} is {@code <message id@sender domain>} on
 * every attempt, so a receiving system that removes duplicates by it can drop a repeated one.
 * <p>
 * Results: SMTP 5xx for the recipient → {@code RECIPIENT_REJECTED}, other 5xx → {@code MESSAGE_REJECTED}, a message
 * that cannot be built → {@code MESSAGE_INVALID}, all three final. SMTP 4xx → {@code PROVIDER_BUSY}, timeout →
 * {@code TIMEOUT}, no connection → {@code CONNECTION}, login refused → {@code PROVIDER_AUTH}, anything else →
 * {@code PROVIDER_ERROR}, all retried.
 */
class SmtpEmailSender implements EmailSender {

    private final JavaMailSender mail;
    private final String from;
    private final String domain;

    SmtpEmailSender(JavaMailSender mail, OutboundProperties.Mail settings) {
        this.mail = mail;
        this.from = settings.from();
        this.domain = from.substring(from.lastIndexOf('@') + 1).replace(">", "").strip();
        if (mail instanceof JavaMailSenderImpl impl) {
            String timeout = Long.toString(settings.operationTimeout().toMillis());
            impl.getJavaMailProperties().setProperty("mail.smtp.connectiontimeout", timeout);
            impl.getJavaMailProperties().setProperty("mail.smtp.timeout", timeout);
            impl.getJavaMailProperties().setProperty("mail.smtp.writetimeout", timeout);
        }
    }

    @Override
    public SendResult send(Email email) {
        try {
            MimeMessage message = newMessage(email);
            MimeMessageHelper helper = new MimeMessageHelper(message, false, "UTF-8");
            helper.setFrom(from);
            helper.setTo(email.to());
            helper.setSubject(email.subject());
            helper.setText(email.body(), false);
            message.setHeader("Content-Language", email.language().getLanguage());
            mail.send(message);
            return new SendResult.Accepted(null);
        } catch (MessagingException | MailParseException | MailPreparationException e) {
            return new SendResult.Reject("MESSAGE_INVALID");
        } catch (MailAuthenticationException e) {
            return new SendResult.Retry("PROVIDER_AUTH", null);
        } catch (MailSendException e) {
            return classify(e);
        } catch (MailException e) {
            return new SendResult.Retry("PROVIDER_ERROR", null);
        }
    }

    private MimeMessage newMessage(Email email) {
        String messageId = "<" + email.messageId() + "@" + domain + ">";
        if (mail instanceof JavaMailSenderImpl impl) {
            Session session = impl.getSession();
            return new MimeMessage(session) {
                @Override
                protected void updateMessageID() throws MessagingException {
                    setHeader("Message-ID", messageId);
                }
            };
        }
        return mail.createMimeMessage();
    }

    static SendResult classify(Throwable failure) {
        boolean timeout = false;
        boolean connection = false;
        for (Throwable cause : causes(failure)) {
            int code = smtpReturnCode(cause);
            if (code >= 400) {
                if (code >= 500) {
                    return new SendResult.Reject(cause.getClass().getName().equals(ADDRESS_FAILED)
                            ? "RECIPIENT_REJECTED" : "MESSAGE_REJECTED");
                }
                return new SendResult.Retry("PROVIDER_BUSY", null);
            }
            timeout |= cause instanceof SocketTimeoutException;
            connection |= cause instanceof ConnectException || cause instanceof UnknownHostException
                    || cause instanceof IOException;
        }
        if (timeout) {
            return new SendResult.Retry("TIMEOUT", null);
        }
        return new SendResult.Retry(connection ? "CONNECTION" : "PROVIDER_ERROR", null);
    }

    private static final String ADDRESS_FAILED = "org.eclipse.angus.mail.smtp.SMTPAddressFailedException";
    private static final Set<String> WITH_RETURN_CODE = Set.of(ADDRESS_FAILED,
            "org.eclipse.angus.mail.smtp.SMTPSendFailedException");

    /**
     * The SMTP reply code that the Angus implementation of Jakarta Mail attaches to its exceptions, or -1. Read by
     * reflection: the implementation is a runtime dependency, its classes are not part of the API.
     */
    static int smtpReturnCode(Throwable cause) {
        if (!WITH_RETURN_CODE.contains(cause.getClass().getName())) {
            return -1;
        }
        try {
            return (int) cause.getClass().getMethod("getReturnCode").invoke(cause);
        } catch (ReflectiveOperationException | ClassCastException e) {
            return -1;
        }
    }

    /** The failure, its causes, the exceptions of each failed message and the chained ones of JavaMail. */
    private static Iterable<Throwable> causes(Throwable failure) {
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        Deque<Throwable> todo = new ArrayDeque<>();
        todo.add(failure);
        while (!todo.isEmpty()) {
            Throwable next = todo.poll();
            if (next == null || !seen.add(next) || seen.size() > 64) {
                continue;
            }
            if (next.getCause() != null) {
                todo.add(next.getCause());
            }
            if (next instanceof MessagingException messaging && messaging.getNextException() != null) {
                todo.add(messaging.getNextException());
            }
            if (next instanceof MailSendException send) {
                send.getFailedMessages().values().forEach(todo::add);
                for (Exception exception : send.getMessageExceptions()) {
                    todo.add(exception);
                }
            }
        }
        return seen;
    }
}
