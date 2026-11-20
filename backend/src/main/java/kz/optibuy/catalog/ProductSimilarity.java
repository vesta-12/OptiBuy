package kz.optibuy.catalog;

import java.math.BigDecimal;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * When two products of the catalog are "similar" (D-35): the same kind of product of another brand or in another pack, for the
 * "similar products" of the product card and the "alternatives" of the optimizer. One place decides, and it needs no database.
 * <p>
 * The name is reduced to the words that name the kind of product: lower case, {@code ё} as {@code е}, the brand, the numbers
 * with a unit or a percent ({@code 400 г}, {@code 1 л}, {@code 12х1 л}, {@code 3,2 %}) and short words are dropped. Two products
 * are similar when at least half of their words (Jaccard) are the same. Of the characteristics that decide whether a product
 * fits ({@code matchRelevant}, e.g. fat) the same value raises the score and a different value makes the products not similar:
 * sour cream of 20 % is not an alternative to sour cream of 15 %. A characteristic that one of the two lacks says nothing.
 * <p>
 * The caller has already chosen the candidates of the same category and the same base unit; this class does not look at them.
 */
public final class ProductSimilarity {

    /** At least this share of the words of the two names must be the same. */
    static final double MIN_SHARE = 0.5;
    /** What the same value of a matching-relevant characteristic adds to the score. */
    static final int SAME_ATTRIBUTE_BONUS = 10;

    private static final Pattern QUANTITY = Pattern.compile("\\d+(?:[.,]\\d+)?\\s*(?:[xх×*]\\s*\\d+(?:[.,]\\d+)?\\s*)?"
            + "(?:%|килограмм(?:а|ов)?|кг|грамм(?:а|ов)?|гр|г|мл|литр(?:а|ов)?|л|штук|шт|дана)(?![\\p{L}\\p{N}])");
    private static final Pattern NOT_A_WORD = Pattern.compile("[^\\p{L}\\p{N}]+");

    private ProductSimilarity() {
    }

    /**
     * One product as the comparison sees it.
     *
     * @param relevant the characteristics that matter for matching ({@code matchRelevant} in its category): key to value
     */
    public record Candidate(String name, String brand, Map<String, String> relevant) {

        public Candidate {
            relevant = Map.copyOf(relevant);
        }
    }

    /**
     * How similar two products are: {@code 0} for "not similar", otherwise the share of the same words in percent
     * (50..100) plus 10 for every characteristic that matters and has the same value.
     */
    public static int score(Candidate first, Candidate second) {
        Set<String> a = words(first);
        Set<String> b = words(second);
        if (a.isEmpty() || b.isEmpty()) {
            return 0;
        }
        Set<String> common = new LinkedHashSet<>(a);
        common.retainAll(b);
        Set<String> all = new LinkedHashSet<>(a);
        all.addAll(b);
        double share = (double) common.size() / all.size();
        if (share < MIN_SHARE) {
            return 0;
        }
        int bonus = 0;
        for (Map.Entry<String, String> attribute : first.relevant().entrySet()) {
            String other = second.relevant().get(attribute.getKey());
            if (other == null) {
                continue;
            }
            if (!sameValue(attribute.getValue(), other)) {
                return 0;
            }
            bonus += SAME_ATTRIBUTE_BONUS;
        }
        return (int) Math.round(share * 100) + bonus;
    }

    /** The words that name the kind of product, see the class comment. */
    public static Set<String> words(Candidate product) {
        String name = ProductNames.key(product.name());
        String brand = ProductNames.key(product.brand());
        if (!brand.isEmpty()) {
            name = Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(brand) + "(?![\\p{L}\\p{N}])").matcher(name).replaceAll(" ");
        }
        name = QUANTITY.matcher(name).replaceAll(" ");
        Set<String> words = new LinkedHashSet<>();
        for (String word : NOT_A_WORD.split(name)) {
            if (word.length() >= 2 && !word.chars().allMatch(Character::isDigit)) {
                words.add(word);
            }
        }
        return words;
    }

    private static boolean sameValue(String first, String second) {
        try {
            return new BigDecimal(first.replace(',', '.')).compareTo(new BigDecimal(second.replace(',', '.'))) == 0;
        } catch (NumberFormatException notNumbers) {
            return ProductNames.key(first).equals(ProductNames.key(second));
        }
    }
}
