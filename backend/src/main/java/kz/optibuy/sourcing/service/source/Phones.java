package kz.optibuy.sourcing.service.source;

import java.util.Optional;
import java.util.Set;

/** Kazakhstan phone numbers: E.164 from the way people write them, the display form, and what is a mobile number. */
public final class Phones {

    /** National numbers (ten digits) starting with these are mobile: +7 70x, 747, 771, 775-778 (WhatsApp is likely there). */
    private static final Set<String> MOBILE_PREFIXES = Set.of("747", "771", "775", "776", "777", "778");

    private Phones() {
    }

    /**
     * {@code 8 (701) 123-45-67}, {@code +7 701 123 45 67}, {@code 7011234567}: {@code +77011234567}. Only numbers of the
     * country code 7 whose national part starts with 6 or 7 are Kazakh; others (a Russian 9xx number) are not wanted.
     */
    public static Optional<String> normalize(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        StringBuilder digits = new StringBuilder();
        for (char c : raw.toCharArray()) {
            if (c >= '0' && c <= '9') {
                digits.append(c);
            }
        }
        String national;
        if (digits.length() == 11 && (digits.charAt(0) == '7' || digits.charAt(0) == '8')) {
            national = digits.substring(1);
        } else if (digits.length() == 10) {
            national = digits.toString();
        } else {
            return Optional.empty();
        }
        if (national.charAt(0) != '7' && national.charAt(0) != '6') {
            return Optional.empty();
        }
        return Optional.of("+7" + national);
    }

    /** {@code +7 701 123 45 67}; anything that is not a normalized Kazakh number is returned as it is. */
    public static String display(String e164) {
        if (e164.length() != 12 || !e164.startsWith("+7")) {
            return e164;
        }
        String n = e164.substring(2);
        return "+7 " + n.substring(0, 3) + " " + n.substring(3, 6) + " " + n.substring(6, 8) + " " + n.substring(8);
    }

    /** A mobile number can have WhatsApp; a landline (+7 727 ...) cannot. */
    public static boolean isMobile(String e164) {
        if (e164.length() != 12 || !e164.startsWith("+7")) {
            return false;
        }
        String national = e164.substring(2);
        return national.startsWith("70") || MOBILE_PREFIXES.contains(national.substring(0, 3));
    }
}
