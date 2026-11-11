package kz.optibuy.shared.outbound;

import java.time.Duration;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;

import kz.optibuy.shared.i18n.ApiLanguages;

/**
 * A message a business operation wants sent, already written in its language: the queue does not render templates
 * ({@code D-23}). Everything here except {@link #category} and {@link #language} is stored only encrypted.
 * <p>
 * The checks are technical bounds, not business rules: an e-mail address must be a single plain address that
 * {@link InternetAddress} accepts strictly, a phone number E.164 as in {@code docs/api/01-identity.md}, and no line
 * break may reach a mail header.
 *
 * @param channel how it travels
 * @param recipient e-mail address or E.164 phone number
 * @param subject subject of an e-mail; {@code null} for an SMS
 * @param body plain text
 * @param language {@code ru} or {@code kk}, kept in the clear for the provider and for inspection
 * @param category what kind of message it is, for example {@code auth.sign-in-code}: kept in the clear, so it must
 *        not carry anything personal
 * @param timeToLive how long it may still be sent; {@code null} for {@code optibuy.outbound.default-ttl}. A code
 *        that is valid for 10 minutes should not arrive after 10 minutes
 */
public record OutboundMessage(Channel channel, String recipient, String subject, String body, Locale language,
        String category, Duration timeToLive) {

    static final Duration MIN_TIME_TO_LIVE = Duration.ofSeconds(1);
    static final int MAX_EMAIL_LENGTH = 254;
    static final int MAX_SUBJECT_LENGTH = 255;
    static final int MAX_EMAIL_BODY_LENGTH = 65_536;
    static final int MAX_SMS_BODY_LENGTH = 1_000;
    static final Pattern E164 = Pattern.compile("^\\+[1-9][0-9]{1,14}$");
    static final Pattern CATEGORY = Pattern.compile("^[a-z][a-z0-9]*([.-][a-z0-9]+)*$");

    public OutboundMessage {
        Objects.requireNonNull(channel, "channel");
        Objects.requireNonNull(recipient, "recipient");
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(language, "language");
        Objects.requireNonNull(category, "category");
        if (!language.equals(ApiLanguages.RU) && !language.equals(ApiLanguages.KK)) {
            throw new IllegalArgumentException("language must be ru or kk: " + language);
        }
        if (!CATEGORY.matcher(category).matches() || category.length() > 64) {
            throw new IllegalArgumentException("bad category '" + category + "'");
        }
        if (body.isBlank()) {
            throw new IllegalArgumentException("body is empty");
        }
        if (timeToLive != null && timeToLive.compareTo(MIN_TIME_TO_LIVE) < 0) {
            throw new IllegalArgumentException("timeToLive must be at least " + MIN_TIME_TO_LIVE);
        }
        switch (channel) {
            case EMAIL -> {
                checkEmail(recipient);
                if (subject == null || subject.isBlank() || subject.length() > MAX_SUBJECT_LENGTH || hasControl(subject)) {
                    throw new IllegalArgumentException("an e-mail needs a one-line subject of at most " + MAX_SUBJECT_LENGTH + " characters");
                }
                if (body.length() > MAX_EMAIL_BODY_LENGTH) {
                    throw new IllegalArgumentException("e-mail body longer than " + MAX_EMAIL_BODY_LENGTH + " characters");
                }
            }
            case SMS -> {
                if (!E164.matcher(recipient).matches()) {
                    throw new IllegalArgumentException("an SMS recipient must be an E.164 number");
                }
                if (subject != null) {
                    throw new IllegalArgumentException("an SMS has no subject");
                }
                if (body.length() > MAX_SMS_BODY_LENGTH) {
                    throw new IllegalArgumentException("SMS body longer than " + MAX_SMS_BODY_LENGTH + " characters");
                }
            }
        }
    }

    public static OutboundMessage email(String to, String subject, String body, Locale language, String category,
            Duration timeToLive) {
        return new OutboundMessage(Channel.EMAIL, to, subject, body, language, category, timeToLive);
    }

    public static OutboundMessage sms(String phone, String body, Locale language, String category, Duration timeToLive) {
        return new OutboundMessage(Channel.SMS, phone, null, body, language, category, timeToLive);
    }

    /** The exception text never repeats the address: it may reach a log. */
    private static void checkEmail(String address) {
        if (address.length() > MAX_EMAIL_LENGTH || hasControl(address)) {
            throw new IllegalArgumentException("bad e-mail address");
        }
        try {
            InternetAddress parsed = new InternetAddress(address, true);
            if (!address.equals(parsed.getAddress()) || parsed.getPersonal() != null || parsed.isGroup()) {
                throw new IllegalArgumentException("bad e-mail address");
            }
        } catch (AddressException e) {
            throw new IllegalArgumentException("bad e-mail address");
        }
    }

    private static boolean hasControl(String value) {
        return value.chars().anyMatch(Character::isISOControl);
    }

    /** Recipient, subject and body never reach a log. */
    @Override
    public String toString() {
        return "OutboundMessage[channel=" + channel + ", category=" + category + ", language=" + language.getLanguage()
                + ", timeToLive=" + timeToLive + ", recipient=***, subject=***, body=***]";
    }
}
