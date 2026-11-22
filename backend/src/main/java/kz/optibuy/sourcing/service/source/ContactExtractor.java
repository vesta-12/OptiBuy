package kz.optibuy.sourcing.service.source;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Phones, e-mails, {@code wa.me} and {@code t.me} links out of the text or the HTML of a page. Regular expressions only:
 * what a page says is data, so nothing here interprets it. The number of contacts of each kind is small on purpose.
 */
public final class ContactExtractor {

    static final int MAX_PHONES = 3;
    static final int MAX_EMAILS = 2;

    private static final Pattern PHONE = Pattern.compile(
            "(?<![\\d])(?:\\+7|8|7)[\\s\\-.]*\\(?\\d{3}\\)?[\\s\\-.]*\\d{3}[\\s\\-.]*\\d{2}[\\s\\-.]*\\d{2}(?![\\d])");
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+\\-]{1,64}@[A-Za-z0-9\\-]{1,63}(?:\\.[A-Za-z0-9\\-]{1,63}){0,4}\\.[A-Za-z]{2,24}");
    private static final Pattern WHATSAPP = Pattern.compile(
            "(?:wa\\.me/|api\\.whatsapp\\.com/send/?\\?(?:[^\"'\\s>]*&)?phone=|whatsapp://send\\?(?:[^\"'\\s>]*&)?phone=)\\+?(\\d{10,15})");
    private static final Pattern TELEGRAM = Pattern.compile("(?:t\\.me|telegram\\.me)/@?([A-Za-z][A-Za-z0-9_]{4,31})(?![A-Za-z0-9_])");
    private static final Pattern SCRIPT_OR_STYLE = Pattern.compile("(?is)<(script|style)\\b.*?</\\1>");
    private static final Pattern TAG = Pattern.compile("(?s)<[^>]*>");
    private static final Set<String> NOT_A_HANDLE = Set.of("share", "joinchat", "addstickers", "iv", "proxy", "socks", "login", "s", "c", "setlanguage");
    private static final Set<String> NOT_AN_EMAIL_END = Set.of("png", "jpg", "jpeg", "gif", "webp", "svg", "css", "js", "ico", "woff", "woff2", "ttf", "pdf");
    private static final Set<String> NOT_AN_EMAIL_HOST = Set.of("example.com", "example.org", "sentry.io", "wixpress.com", "domain.com", "email.com");

    private ContactExtractor() {
    }

    /** The found contacts in the order WHATSAPP, EMAIL, TELEGRAM, PHONE; no duplicates. */
    public static List<RawContact> extract(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String source = SCRIPT_OR_STYLE.matcher(text).replaceAll(" ");
        Set<String> whatsapp = new LinkedHashSet<>();
        Matcher wa = WHATSAPP.matcher(source);
        while (wa.find() && whatsapp.size() < 1) {
            Phones.normalize(wa.group(1)).ifPresent(whatsapp::add);
        }
        Set<String> emails = new LinkedHashSet<>();
        Matcher mail = EMAIL.matcher(source);
        while (mail.find() && emails.size() < MAX_EMAILS) {
            String address = mail.group().toLowerCase(Locale.ROOT);
            if (plausibleEmail(address)) {
                emails.add(address);
            }
        }
        Set<String> handles = new LinkedHashSet<>();
        Matcher tg = TELEGRAM.matcher(source);
        while (tg.find() && handles.size() < 1) {
            String handle = tg.group(1).toLowerCase(Locale.ROOT);
            if (!NOT_A_HANDLE.contains(handle)) {
                handles.add(handle);
            }
        }
        Set<String> phones = new LinkedHashSet<>();
        Matcher phone = PHONE.matcher(source);
        while (phone.find() && phones.size() < MAX_PHONES) {
            Phones.normalize(phone.group()).ifPresent(phones::add);
        }
        List<RawContact> found = new ArrayList<>();
        whatsapp.forEach(value -> found.add(new RawContact(SourcingChannel.WHATSAPP, value)));
        emails.forEach(value -> found.add(new RawContact(SourcingChannel.EMAIL, value)));
        handles.forEach(value -> found.add(new RawContact(SourcingChannel.TELEGRAM, value)));
        phones.forEach(value -> found.add(new RawContact(SourcingChannel.PHONE, value)));
        return found;
    }

    /** The text of a page without scripts, styles and tags, for the search of words. */
    public static String visibleText(String html) {
        if (html == null) {
            return "";
        }
        return TAG.matcher(SCRIPT_OR_STYLE.matcher(html).replaceAll(" ")).replaceAll(" ").replaceAll("\\s+", " ").strip();
    }

    private static boolean plausibleEmail(String address) {
        int at = address.indexOf('@');
        String host = address.substring(at + 1);
        String end = host.substring(host.lastIndexOf('.') + 1);
        return !NOT_AN_EMAIL_END.contains(end) && !NOT_AN_EMAIL_HOST.contains(host) && !host.startsWith("-");
    }
}
