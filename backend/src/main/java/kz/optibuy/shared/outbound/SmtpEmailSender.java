package kz.optibuy.shared.outbound;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Properties;
import java.util.regex.Pattern;

import javax.net.ssl.SSLSocketFactory;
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
 * Time: every network operation (connect, each read, each write) is limited to
 * {@code optibuy.outbound.mail.operation-timeout}, for {@code smtp} and {@code smtps} alike, and the whole conversation
 * to {@link OutboundProperties.Mail#sendDeadline()} by {@link DeadlineSockets} (audit F1). The lease is at least twice
 * that. The {@code Message-ID} is {@code <message id@sender domain>} on every attempt, so a receiving system that
 * removes duplicates by it can drop a repeated one. UTF-8 addresses are allowed ({@code mail.mime.allowutf8}); a
 * server without SMTPUTF8 refuses them, and that is reported.
 * <p>
 * Results (audit F2: only what is wrong with this recipient or this message is final):
 * <ul>
 * <li>final: 5xx to {@code RCPT} → {@code RECIPIENT_REJECTED}, except policy refusals (5.7.x, for example relay
 * denied) → {@code PROVIDER_CONFIG}, retried; 5xx to {@code DATA} or to the end of the data →
 * {@code MESSAGE_REJECTED}; a message that cannot be built → {@code MESSAGE_INVALID};
 * <li>retried, an operator must look: login refused or 530/534/535/538 → {@code PROVIDER_AUTH}; 5xx to
 * {@code MAIL FROM} or to any other command → {@code PROVIDER_CONFIG};
 * <li>retried: 4xx → {@code PROVIDER_BUSY}, time out → {@code TIMEOUT}, no connection → {@code CONNECTION}, anything
 * else → {@code PROVIDER_ERROR}.
 * </ul>
 */
class SmtpEmailSender implements EmailSender {

    private final JavaMailSender mail;
    private final String from;
    private final String domain;
    private final Duration deadline;
    private final DeadlineSockets sockets = new DeadlineSockets();

    SmtpEmailSender(JavaMailSender mail, OutboundProperties.Mail settings) {
        this.mail = mail;
        this.from = settings.from();
        this.domain = from.substring(from.lastIndexOf('@') + 1).replace(">", "").strip();
        this.deadline = settings.sendDeadline();
        if (!(mail instanceof JavaMailSenderImpl impl)) {
            throw new IllegalStateException("the SMTP sender needs a JavaMailSenderImpl to bound its time");
        }
        Properties properties = new Properties();
        properties.putAll(impl.getJavaMailProperties());
        String timeout = Long.toString(settings.operationTimeout().toMillis());
        // Jakarta Mail reads "mail.<protocol>.*": smtps (implicit TLS, port 465) would ignore the smtp settings
        for (String protocol : new String[] {"smtp", "smtps"}) {
            String prefix = "mail." + protocol + ".";
            if (properties.get(prefix + "ssl.trust") != null) {
                // a custom socket factory makes Jakarta Mail ignore ssl.trust; trust is configured by an SSL bundle
                throw new IllegalStateException(prefix + "ssl.trust is not supported; use spring.mail.ssl.bundle");
            }
            properties.setProperty(prefix + "connectiontimeout", timeout);
            properties.setProperty(prefix + "timeout", timeout);
            properties.setProperty(prefix + "writetimeout", timeout);
            // after the server accepted the message, do not wait for its answer to QUIT: a slow QUIT would turn an
            // accepted message into a timeout and a second send (re-audit R2)
            properties.setProperty(prefix + "quitwait", "false");
            properties.put(prefix + "socketFactory", sockets.plain());
            // keep the TLS settings of spring.mail.ssl.bundle, if any, and only record their sockets (re-audit R3)
            Object configured = properties.get(prefix + "ssl.socketFactory");
            properties.put(prefix + "ssl.socketFactory",
                    sockets.tls(configured instanceof SSLSocketFactory factory ? factory : null));
        }
        properties.setProperty("mail.mime.allowutf8", "true");
        // also drops a Session created earlier, which would still hold the old settings
        impl.setJavaMailProperties(properties);
    }

    @Override
    public SendResult send(Email email) {
        DeadlineSockets.Outcome<SendResult> outcome = sockets.within(deadline, () -> attempt(email));
        // a message the server accepted stays accepted, even if the deadline struck right after (re-audit R2)
        if (outcome.result() instanceof SendResult.Accepted) {
            return outcome.result();
        }
        return outcome.expired() ? new SendResult.Retry("TIMEOUT", null) : outcome.result();
    }

    private SendResult attempt(Email email) {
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
                return classify(code, cause.getClass().getName().equals(ADDRESS_FAILED), smtpCommand(cause),
                        cause.getMessage());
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

    /** RFC 3463 class 5.7: security or policy, for example "relay access denied" — our account, not the address. */
    private static final Pattern POLICY = Pattern.compile("(^|\\D)5\\.7\\.\\d{1,3}(\\D|$)");

    private static SendResult classify(int code, boolean recipient, String command, String reply) {
        if (code == 530 || code == 534 || code == 535 || code == 538) {
            return new SendResult.Retry("PROVIDER_AUTH", null);
        }
        if (code < 500) {
            return new SendResult.Retry("PROVIDER_BUSY", null);
        }
        if (recipient) {
            // a policy refusal at RCPT usually means this sender may not relay: every message would fail (re-audit R5)
            return reply != null && POLICY.matcher(reply).find() ? new SendResult.Retry("PROVIDER_CONFIG", null)
                    : new SendResult.Reject("RECIPIENT_REJECTED");
        }
        String upper = command == null ? "" : command.strip().toUpperCase(Locale.ROOT);
        if (upper.equals("DATA") || upper.equals(".")) {
            return new SendResult.Reject("MESSAGE_REJECTED");
        }
        // MAIL FROM refused, or a command we cannot tell: the sender or the account, not this message
        return new SendResult.Retry("PROVIDER_CONFIG", null);
    }

    /** The SMTP command an Angus exception was raised for, or {@code null}. */
    static String smtpCommand(Throwable cause) {
        if (!WITH_RETURN_CODE.contains(cause.getClass().getName())) {
            return null;
        }
        try {
            return (String) cause.getClass().getMethod("getCommand").invoke(cause);
        } catch (ReflectiveOperationException | ClassCastException e) {
            return null;
        }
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
