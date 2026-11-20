package kz.optibuy.catalog;

import java.util.Locale;

/**
 * The one place that decides how the brand is written into the name of a product and when two brands or names are the same
 * (D-34). The brand is part of the product: «Сметана 20 % 400 г» of two brands are two products.
 */
public final class ProductNames {

    private static final String QUOTES = "«»\"'“”„‘’`";

    private ProductNames() {
    }

    /**
     * The name a client shows: «Name «Brand»». The name alone when there is no brand or the name already contains it (case is
     * ignored).
     */
    public static String display(String name, String brand) {
        if (name == null || brand == null || brand.isBlank()) {
            return name;
        }
        String cleaned = brand.strip();
        if (name.toLowerCase(Locale.ROOT).contains(cleaned.toLowerCase(Locale.ROOT))) {
            return name;
        }
        return name + " «" + cleaned + "»";
    }

    /**
     * A brand as it is stored: spaces collapsed, the quotes around it removed, {@code null} when nothing is left.
     * {@code "«Ферма  Алатау»"} is {@code "Ферма Алатау"}.
     */
    public static String cleanBrand(String brand) {
        if (brand == null) {
            return null;
        }
        String text = brand.strip().replaceAll("\s+", " ");
        int start = 0;
        int end = text.length();
        while (start < end && isQuoteOrSpace(text.charAt(start))) {
            start++;
        }
        while (end > start && isQuoteOrSpace(text.charAt(end - 1))) {
            end--;
        }
        String cleaned = text.substring(start, end);
        return cleaned.isEmpty() ? null : cleaned;
    }

    /**
     * The key two names or two brands are compared by: lower case, {@code ё} as {@code е}, no quotes, spaces collapsed. A
     * missing value and a blank one are the same, the empty key. The SQL of the duplicate search spells the same rule.
     */
    public static String key(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(text.length());
        for (char c : text.toLowerCase(Locale.ROOT).toCharArray()) {
            if (QUOTES.indexOf(c) < 0) {
                out.append(c == 'ё' ? 'е' : c);
            }
        }
        return out.toString().replaceAll("\s+", " ").strip();
    }

    private static boolean isQuoteOrSpace(char c) {
        return QUOTES.indexOf(c) >= 0 || Character.isWhitespace(c);
    }
}
