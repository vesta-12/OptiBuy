package kz.optibuy.shared.money;

import java.math.BigDecimal;
import java.util.regex.Pattern;

import kz.optibuy.shared.api.InvalidValueException;

/**
 * The contract's {@code Decimal}: a decimal number in a JSON string, such as {@code "20"}, {@code "1.5"}
 * or {@code "7200.00"}. A JSON number could already have been through a float in the client, and text
 * like {@code 1E+1000000} is an easy way to ask for a million digits later on, so only the plain form
 * is read.
 */
public final class DecimalText {

    private static final int MAX_LENGTH = 64;
    private static final Pattern PLAIN = Pattern.compile("-?\\d+(\\.\\d+)?");

    private DecimalText() {
    }

    public static BigDecimal parse(String field, String text) {
        if (text == null || text.length() > MAX_LENGTH || !PLAIN.matcher(text).matches()) {
            throw new InvalidValueException(field, "Not a plain decimal number: "
                    + (text == null ? "null" : text.substring(0, Math.min(text.length(), MAX_LENGTH))));
        }
        return new BigDecimal(text);
    }

    /**
     * A value as Jackson read it: null stays null for the caller to judge. Anything but a string is the
     * wrong type, which the contract answers differently from a wrong value.
     */
    public static BigDecimal fromJson(String field, Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof String text) {
            return parse(field, text);
        }
        throw new IllegalArgumentException("A decimal must be a JSON string");
    }
}
