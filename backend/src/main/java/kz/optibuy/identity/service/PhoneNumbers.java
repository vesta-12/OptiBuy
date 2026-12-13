package kz.optibuy.identity.service;

import java.util.Optional;

/** Phones of Kazakhstan: any usual way of writing, stored as {@code +7XXXXXXXXXX}. */
public final class PhoneNumbers {

    private PhoneNumbers() {
    }

    /** @return the number as {@code +7XXXXXXXXXX}, or empty if the text is not a number of Kazakhstan ({@code +7}, {@code 8} or no prefix, ten digits starting with 6 or 7) */
    public static Optional<String> normalize(String text) {
        if (text == null) {
            return Optional.empty();
        }
        StringBuilder digits = new StringBuilder();
        for (char c : text.strip().toCharArray()) {
            if (c >= '0' && c <= '9') {
                digits.append(c);
            } else if (!(c == '+' || c == ' ' || c == '-' || c == '(' || c == ')' || c == '.' || c == ' ')) {
                return Optional.empty();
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
        return national.charAt(0) == '7' || national.charAt(0) == '6' ? Optional.of("+7" + national) : Optional.empty();
    }
}
