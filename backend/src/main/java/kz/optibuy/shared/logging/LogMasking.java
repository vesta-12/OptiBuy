package kz.optibuy.shared.logging;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The last line of defence of the logs (B0-10): e-mail addresses, phone numbers, passwords, tokens and session
 * cookies are masked in every text that reaches a log line, the message, the stack trace and the context fields
 * alike. The first line stays the rule that code does not log personal data or secrets at all; this catches what
 * slips through anyway, typically the text of a third-party exception ({@code Key (email)=(a@b.kz) already exists}).
 * <ul>
 *   <li>e-mail: the first character and the domain stay, {@code anna@mail.kz} → {@code a***@mail.kz};</li>
 *   <li>phone: the last two digits stay, {@code +7 701 123 45 67} → {@code +7********67};</li>
 *   <li>{@code Bearer …}, a JWT, and the value after a sensitive key ({@code password=…}, {@code "token": "…"},
 *       {@code OPTIBUY_SESSION=…}, {@code XSRF-TOKEN=…}, {@code Authorization: …}) → {@code ***};</li>
 *   <li>a field whose name is sensitive ({@code password}, {@code session.id}) → {@code ***} whatever its value.</li>
 * </ul>
 * The patterns are deliberately generous: masking an innocent number now and then is cheaper than a leaked one.
 * UUIDs, hashes and timestamps are left alone (letters, dashes or the wrong length around the digits).
 */
public final class LogMasking {

    static final String MASK = "***";

    /**
     * Letters and digits of any script (Cyrillic addresses too), the local part may start with {@code _}, and the
     * {@code @} may be URL-encoded ({@code anna%40mail.kz}, as in a query string that Tomcat quotes). Audit A2.
     */
    private static final Pattern EMAIL = Pattern.compile(
            "(?<![\\p{L}\\p{N}._%+'-])([\\p{L}\\p{N}_])[\\p{L}\\p{N}._%+'-]*(?:@|%40)"
                    + "((?:[\\p{L}\\p{N}](?:[\\p{L}\\p{N}-]*[\\p{L}\\p{N}])?\\.)+(?:\\p{L}{2,}|(?i:xn--[a-z0-9-]+)))"
                    + "(?![\\p{L}\\p{N}_-])");

    /**
     * A Kazakhstan number in the usual spellings ({@code +77011234567}, {@code 77011234567} as in a WhatsApp link,
     * {@code 8 (701) 123-45-67}, the bare 10 digits {@code 7011234567} of a database key) and any international
     * one of 10 to 15 digits written with {@code +}. Not inside a word, a UUID or a longer number.
     */
    private static final Pattern PHONE = Pattern.compile(
            "(?<![\\w+-])(?:\\+?7|8)[\\s-]?\\(?\\d{3}\\)?[\\s-]?\\d{3}[\\s-]?\\d{2}[\\s-]?\\d{2}(?![\\w-])"
                    + "|(?<![\\w+-])7\\d{9}(?![\\w-])"
                    + "|(?<![\\w+-])\\+\\d(?:[\\s-]?\\d){9,14}(?![\\w-])");

    private static final Pattern BEARER = Pattern.compile("(?i)\\b(bearer|basic)\\s+[A-Za-z0-9._~+/=-]+");

    private static final Pattern JWT = Pattern.compile("\\beyJ[A-Za-z0-9_-]{5,}\\.[A-Za-z0-9_-]{5,}\\.[A-Za-z0-9_-]+");

    private static final String SECRET_WORDS = "password|passwd|pwd|secret|token|api[_-]?key|authorization|cookie"
            + "|session|(?<![a-z])otp(?![a-z])|verification[_-]?code|confirmation[_-]?code|one[_-]?time[_-]?code";

    /**
     * A sensitive key, then {@code =} or {@code :}, then the value: a quoted one up to its closing quote, spaces
     * included; otherwise up to a separator or whitespace, with an auth scheme taken along ({@code Authorization:
     * Bearer <opaque>}). The key may be part of a longer name: {@code newPassword}, {@code X-XSRF-TOKEN},
     * {@code rate-limit.secret}. It starts where a name starts, which also keeps a long run of letters from costing
     * a quadratic search (audit A5).
     */
    private static final Pattern SECRET_VALUE = Pattern.compile(
            "(?i)(?<![\\w.-])([\\w.-]*(?:" + SECRET_WORDS + ")[\\w.-]*)(\"?\\s*[:=]\\s*)"
                    + "(\"[^\"]*\"?|'[^']*'?|(?:(?:bearer|basic|digest|negotiate)\\s+)?[^\\s\"',;&}\\]]+)");

    /** A field whose name says it holds a secret: its whole value is masked, whatever it looks like. */
    private static final Pattern SECRET_NAME = Pattern.compile("(?i).*(?:" + SECRET_WORDS + ").*");

    private LogMasking() {
    }

    /** @return the text with personal data and secrets masked; {@code null} stays {@code null} */
    public static String mask(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String masked = text;
        if (masked.indexOf('@') >= 0 || masked.contains("%40")) {
            masked = EMAIL.matcher(masked).replaceAll(m -> Matcher.quoteReplacement(m.group(1) + MASK + "@" + m.group(2)));
        }
        masked = SECRET_VALUE.matcher(masked).replaceAll(m -> Matcher.quoteReplacement(m.group(1) + m.group(2)
                + quoted(m.group(3))));
        masked = BEARER.matcher(masked).replaceAll(m -> Matcher.quoteReplacement(m.group(1) + " " + MASK));
        masked = JWT.matcher(masked).replaceAll(MASK);
        masked = PHONE.matcher(masked).replaceAll(m -> Matcher.quoteReplacement(maskPhone(m.group())));
        return masked;
    }

    /** Whether a log field of this name holds a secret ({@code password}, {@code session.id}, {@code apiKey}…). */
    public static boolean isSecretName(String name) {
        return name != null && SECRET_NAME.matcher(name).matches();
    }

    /**
     * A field of a log line (audit A3): masked whole if its name says it is secret, otherwise by its text. Numbers
     * and booleans stay as they are; any other value is written as its masked text.
     */
    static Object maskField(String name, Object value) {
        if (value == null || value instanceof Number || value instanceof Boolean) {
            return value;
        }
        if (isSecretName(name)) {
            return MASK;
        }
        return mask(value instanceof String text ? text : String.valueOf(value));
    }

    /** The mask in the quotes the value had, so that a JSON text stays JSON. */
    private static String quoted(String value) {
        char first = value.charAt(0);
        return first == '"' || first == '\'' ? first + MASK + first : MASK;
    }

    private static String maskPhone(String phone) {
        String digits = phone.replaceAll("\\D", "");
        String prefix = phone.startsWith("+") ? "+" + digits.charAt(0) : digits.substring(0, 1);
        int hidden = digits.length() - 1 - 2;
        return prefix + "*".repeat(Math.max(hidden, 0)) + digits.substring(digits.length() - 2);
    }
}
