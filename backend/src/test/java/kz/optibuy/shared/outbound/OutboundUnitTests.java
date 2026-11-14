package kz.optibuy.shared.outbound;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.InternetAddress;

import org.eclipse.angus.mail.smtp.SMTPAddressFailedException;
import org.eclipse.angus.mail.smtp.SMTPSendFailedException;
import org.junit.jupiter.api.Test;
import org.springframework.mail.MailSendException;

import kz.optibuy.shared.i18n.ApiLanguages;

/** Checks of a message, of the settings, of the retry arithmetic and of the SMTP result codes. */
class OutboundUnitTests {

    private static final OutboundProperties.Retry RETRY = OutboundTestSupport.RETRY;
    /** Fixed: a random UUID in toString() would now and then contain the "7701" or "123456" looked for. */
    private static final java.util.UUID FIXED_ID = java.util.UUID.fromString("00000000-0000-4000-8000-00000000000f");

    @Test
    void aMessageAcceptsPlainAddressesAndE164() {
        assertThatCode(() -> OutboundMessage.email("a.b+tag@sub.example.kz", "Тема", "Текст", ApiLanguages.RU, "auth.code", null))
                .doesNotThrowAnyException();
        assertThatCode(() -> OutboundMessage.email("пользователь@пример.қаз", "S", "B", ApiLanguages.KK, "x", Duration.ofMinutes(5)))
                .as("international addresses are legitimate").doesNotThrowAnyException();
        assertThatCode(() -> OutboundMessage.sms("+77011234567", "Код", ApiLanguages.KK, "auth.sign-in-code", null))
                .doesNotThrowAnyException();
    }

    @Test
    void aMessageRefusesWhatCouldBreakAHeaderOrAProvider() {
        String secretAddress = "victim@example.test";
        for (String bad : new String[] {"no-at-sign", "a@b@c", "Name <" + secretAddress + ">", secretAddress + "\r\nBcc: x@y.z",
                secretAddress + ",other@example.test", " " + secretAddress, "x".repeat(250) + "@a.kz"}) {
            assertThatThrownBy(() -> OutboundMessage.email(bad, "S", "B", ApiLanguages.RU, "x", null))
                    .as(bad).isInstanceOf(IllegalArgumentException.class).hasMessageNotContaining("victim");
        }
        assertThatThrownBy(() -> OutboundMessage.email(secretAddress, "Тема\r\nBcc: x@y.z", "B", ApiLanguages.RU, "x", null))
                .hasMessageContaining("one-line subject");
        assertThatThrownBy(() -> OutboundMessage.email(secretAddress, " ", "B", ApiLanguages.RU, "x", null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> OutboundMessage.email(secretAddress, "S", "x".repeat(65_537), ApiLanguages.RU, "x", null))
                .isInstanceOf(IllegalArgumentException.class);
        for (String bad : new String[] {"77011234567", "+07011234567", "+7 701 123 45 67", "+1234567890123456"}) {
            assertThatThrownBy(() -> OutboundMessage.sms(bad, "B", ApiLanguages.RU, "x", null)).as(bad)
                    .hasMessageContaining("E.164");
        }
        assertThatThrownBy(() -> OutboundMessage.sms("+77011234567", "x".repeat(1001), ApiLanguages.RU, "x", null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OutboundMessage(Channel.SMS, "+77011234567", "subject", "B", ApiLanguages.RU, "x", null))
                .hasMessageContaining("no subject");
        assertThatThrownBy(() -> OutboundMessage.sms("+77011234567", " ", ApiLanguages.RU, "x", null)).hasMessageContaining("empty");
        assertThatThrownBy(() -> OutboundMessage.sms("+77011234567", "B", Locale.ENGLISH, "x", null)).hasMessageContaining("ru or kk");
        assertThatThrownBy(() -> OutboundMessage.sms("+77011234567", "B", ApiLanguages.RU, "User@Mail", null))
                .hasMessageContaining("category");
        assertThatThrownBy(() -> OutboundMessage.sms("+77011234567", "B", ApiLanguages.RU, "x", Duration.ZERO))
                .hasMessageContaining("at least");
        // under a millisecond would be stored as 0 ms and break the table's check, failing the business operation (F11)
        assertThatThrownBy(() -> OutboundMessage.sms("+77011234567", "B", ApiLanguages.RU, "x", Duration.ofNanos(500)))
                .hasMessageContaining("at least");
        assertThatCode(() -> OutboundMessage.sms("+77011234567", "B", ApiLanguages.RU, "x", Duration.ofSeconds(1)))
                .doesNotThrowAnyException();
    }

    @Test
    void aMessageNeverPrintsItsSecrets() {
        OutboundMessage message = OutboundMessage.email("buyer@example.test", "Тема", "Код 123456", ApiLanguages.RU, "auth.code", null);
        assertThat(message.toString()).doesNotContain("buyer").doesNotContain("Тема").doesNotContain("123456").contains("auth.code");
        assertThat(new EmailSender.Email(FIXED_ID, "buyer@example.test", "Тема", "Код 123456", ApiLanguages.RU)
                .toString()).doesNotContain("buyer").doesNotContain("123456");
        assertThat(new SmsSender.Sms(FIXED_ID, "+77011234567", "Код 123456", ApiLanguages.RU).toString())
                .doesNotContain("7701").doesNotContain("123456");
    }

    @Test
    void settingsOutOfRangeStopTheStart() {
        OutboundProperties ok = OutboundTestSupport.defaults();
        assertThatThrownBy(() -> new OutboundProperties.Retry(0, Duration.ofSeconds(30), Duration.ofMinutes(15), 0.2))
                .hasMessageContaining("max-attempts");
        assertThatThrownBy(() -> new OutboundProperties.Retry(6, Duration.ofMillis(10), Duration.ofMinutes(15), 0.2))
                .hasMessageContaining("initial-delay");
        assertThatThrownBy(() -> new OutboundProperties.Retry(6, Duration.ofMinutes(1), Duration.ofSeconds(30), 0.2))
                .hasMessageContaining("max-delay");
        assertThatThrownBy(() -> new OutboundProperties.Retry(6, Duration.ofSeconds(30), Duration.ofMinutes(15), Double.NaN))
                .hasMessageContaining("jitter");
        assertThatThrownBy(() -> new OutboundProperties.Worker(true, Duration.ofSeconds(1), 0, Duration.ofMinutes(2)))
                .hasMessageContaining("concurrency");
        assertThatThrownBy(() -> new OutboundProperties.Worker(true, Duration.ZERO, 2, Duration.ofMinutes(2)))
                .hasMessageContaining("poll-interval");
        assertThatThrownBy(() -> new OutboundProperties.Cleanup(true, Duration.ofHours(1), Duration.ofMinutes(5), 10))
                .hasMessageContaining("retention");
        assertThatThrownBy(() -> new OutboundProperties.Mail(true, "", Duration.ofSeconds(10))).hasMessageContaining("MAIL_FROM");
        assertThatThrownBy(() -> new OutboundProperties.Mail(true, "not an address", Duration.ofSeconds(10)))
                .hasMessageContaining("not a valid address");
        // the lease must outlast a slow SMTP conversation
        assertThatThrownBy(() -> new OutboundProperties(ok.keys(), ok.activeKey(), ok.defaultTtl(), ok.maxTtl(),
                new OutboundProperties.Mail(true, "noreply@optibuy.test", Duration.ofSeconds(10)), ok.sms(),
                new OutboundProperties.Worker(true, Duration.ofSeconds(1), 2, Duration.ofSeconds(119)), ok.retry(), ok.cleanup()))
                .hasMessageContaining("at least 12 x");
        assertThatThrownBy(() -> new OutboundProperties(ok.keys(), ok.activeKey(), Duration.ofDays(2), Duration.ofDays(1),
                ok.mail(), ok.sms(), ok.worker(), ok.retry(), ok.cleanup())).hasMessageContaining("default-ttl");
        assertThat(new OutboundProperties.Mail(false, null, Duration.ofSeconds(10)).sendDeadline()).isEqualTo(Duration.ofMinutes(1));
        assertThatThrownBy(() -> new OutboundProperties(null, "k", ok.defaultTtl(), ok.maxTtl(), ok.mail(), ok.sms(),
                ok.worker(), ok.retry(), ok.cleanup())).hasMessageContaining("OUTBOUND_KEYS");
    }

    @Test
    void retriesBackOffExponentiallyUpToTheCap() {
        RetryPolicy middle = new RetryPolicy(RETRY, () -> 0.5);
        assertThat(middle.delayAfter(1, null)).isEqualTo(Duration.ofSeconds(30));
        assertThat(middle.delayAfter(2, null)).isEqualTo(Duration.ofSeconds(60));
        assertThat(middle.delayAfter(3, null)).isEqualTo(Duration.ofSeconds(120));
        assertThat(middle.delayAfter(5, null)).isEqualTo(Duration.ofSeconds(480));
        assertThat(middle.delayAfter(6, null)).isEqualTo(Duration.ofMinutes(15));
        assertThat(middle.delayAfter(Integer.MAX_VALUE, null)).as("no overflow").isEqualTo(Duration.ofMinutes(15));
        assertThatThrownBy(() -> middle.delayAfter(0, null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void jitterStaysWithinItsShare() {
        assertThat(new RetryPolicy(RETRY, () -> 0.0).delayAfter(1, null)).isEqualTo(Duration.ofSeconds(24));
        assertThat(new RetryPolicy(RETRY, () -> 0.999_999).delayAfter(1, null).toMillis()).isBetween(35_999L, 36_000L);
        assertThat(new RetryPolicy(RETRY, () -> 0.0).delayAfter(100, null)).isEqualTo(Duration.ofMinutes(12));
        RetryPolicy random = new RetryPolicy(RETRY);
        for (int i = 0; i < 1_000; i++) {
            assertThat(random.delayAfter(2, null).toMillis()).isBetween(48_000L, 72_000L);
        }
    }

    @Test
    void aProvidersRetryAfterIsRespectedButBounded() {
        RetryPolicy middle = new RetryPolicy(RETRY, () -> 0.5);
        assertThat(middle.delayAfter(1, Duration.ofMinutes(10))).isEqualTo(Duration.ofMinutes(10));
        assertThat(middle.delayAfter(1, Duration.ofSeconds(5))).as("shorter than ours: ours wins").isEqualTo(Duration.ofSeconds(30));
        assertThat(middle.delayAfter(1, Duration.ofDays(365_000))).isEqualTo(Duration.ofDays(1));
        assertThat(new SendResult.Retry("X", Duration.ofSeconds(-5)).retryAfter()).isNull();
        OutboundProperties.Retry tiny = new OutboundProperties.Retry(3, Duration.ofSeconds(1), Duration.ofSeconds(1), 0.5);
        assertThat(new RetryPolicy(tiny, () -> 0.0).delayAfter(1, null)).as("never below a second").isEqualTo(Duration.ofSeconds(1));
    }

    @Test
    void resultCodesAreShortWordsOnly() {
        assertThatThrownBy(() -> new SendResult.Reject("bad code")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SendResult.Retry("user@example.test", null)).isInstanceOf(IllegalArgumentException.class);
        assertThat(OutboundProcessor.reference("abc-123")).isEqualTo("abc-123");
        assertThat(OutboundProcessor.reference("has space")).isNull();
        assertThat(OutboundProcessor.reference("x".repeat(201))).isNull();
        assertThat(OutboundProcessor.reference("ключ")).isNull();
    }

    @Test
    void smtpFailuresAreClassified() throws Exception {
        InternetAddress to = new InternetAddress("x@example.test");
        assertThat(SmtpEmailSender.classify(failed(new SMTPAddressFailedException(to, "RCPT", 550, "no such user"))))
                .isEqualTo(new SendResult.Reject("RECIPIENT_REJECTED"));
        assertThat(SmtpEmailSender.classify(failed(new SMTPAddressFailedException(to, "RCPT", 554, "554 5.7.1 Relay access denied"))))
                .isEqualTo(new SendResult.Retry("PROVIDER_CONFIG", null));
        assertThat(SmtpEmailSender.classify(failed(new SMTPAddressFailedException(to, "RCPT", 550, "550 5.1.1 User unknown"))))
                .isEqualTo(new SendResult.Reject("RECIPIENT_REJECTED"));
        // the policy class is read from the code only, not from an address quoted later in the reply
        assertThat(SmtpEmailSender.classify(failed(new SMTPAddressFailedException(to, "RCPT", 550,
                "550 5.1.1 <a5.7.1@example.test>: unknown"))))
                .isEqualTo(new SendResult.Reject("RECIPIENT_REJECTED"));
        assertThat(SmtpEmailSender.classify(failed(new SMTPAddressFailedException(to, "RCPT", 452, "mailbox full"))))
                .isEqualTo(new SendResult.Retry("PROVIDER_BUSY", null));
        assertThat(SmtpEmailSender.classify(failed(new SMTPSendFailedException("DATA", 554, "spam", null, null, null, null))))
                .isEqualTo(new SendResult.Reject("MESSAGE_REJECTED"));
        assertThat(SmtpEmailSender.classify(failed(new SMTPSendFailedException(".", 554, "spam", null, null, null, null))))
                .isEqualTo(new SendResult.Reject("MESSAGE_REJECTED"));
        // the sender or the account is wrong, not this message: retried and logged as an error (audit F2)
        assertThat(SmtpEmailSender.classify(failed(new SMTPSendFailedException("MAIL FROM:<noreply@optibuy.test>", 553,
                "sender not allowed", null, null, null, null)))).isEqualTo(new SendResult.Retry("PROVIDER_CONFIG", null));
        assertThat(SmtpEmailSender.classify(failed(new SMTPSendFailedException("MAIL FROM:<noreply@optibuy.test>", 530,
                "authentication required", null, null, null, null)))).isEqualTo(new SendResult.Retry("PROVIDER_AUTH", null));
        assertThat(SmtpEmailSender.classify(failed(new SMTPSendFailedException("DATA", 535, "auth", null, null, null, null))))
                .isEqualTo(new SendResult.Retry("PROVIDER_AUTH", null));
        assertThat(SmtpEmailSender.classify(failed(new SMTPSendFailedException("RSET", 502, "no", null, null, null, null))))
                .isEqualTo(new SendResult.Retry("PROVIDER_CONFIG", null));
        assertThat(SmtpEmailSender.classify(failed(new SMTPSendFailedException("DATA", 421, "later", null, null, null, null))))
                .isEqualTo(new SendResult.Retry("PROVIDER_BUSY", null));
        assertThat(SmtpEmailSender.classify(new MailSendException("connect", new MessagingException("x", new ConnectException()))))
                .isEqualTo(new SendResult.Retry("CONNECTION", null));
        assertThat(SmtpEmailSender.classify(new MailSendException("read", new MessagingException("x", new SocketTimeoutException()))))
                .isEqualTo(new SendResult.Retry("TIMEOUT", null));
        assertThat(SmtpEmailSender.classify(new MailSendException("odd"))).isEqualTo(new SendResult.Retry("PROVIDER_ERROR", null));
        // the code is found through JavaMail's chain of exceptions too
        MessagingException outer = new MessagingException("send failed");
        outer.setNextException(new SMTPAddressFailedException(to, "RCPT", 550, "no"));
        assertThat(SmtpEmailSender.classify(new MailSendException("x", outer))).isEqualTo(new SendResult.Reject("RECIPIENT_REJECTED"));
    }

    private static MailSendException failed(Exception exception) {
        return new MailSendException(Map.of(new Object(), exception));
    }
}
