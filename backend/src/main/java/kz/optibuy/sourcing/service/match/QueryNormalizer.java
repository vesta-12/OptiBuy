package kz.optibuy.sourcing.service.match;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Turns the text of a request into words the classifier and the scoring compare: lower case, {@code ё} as {@code е},
 * quantities with units and percents dropped ({@code 1 л}, {@code 33 %}, {@code 400 г}, {@code 12х1 л}), stop words dropped,
 * Russian words reduced to a stem by a light suffix stemmer. Kazakh words are not stemmed: they are told apart by their own
 * letters, and a Russian suffix rule would damage them.
 */
public final class QueryNormalizer {

    private static final Pattern QUANTITY = Pattern.compile("\\d+(?:[.,]\\d+)?\\s*(?:[xх×*]\\s*\\d+(?:[.,]\\d+)?\\s*)?"
            + "(?:%|килограмм\\p{L}*|кг|грамм\\p{L}*|гр|г|мл|литр\\p{L}*|л|штук\\p{L}*|шт|дана|упак\\p{L}*|уп|мм|см)?(?![\\p{L}\\p{N}])");
    private static final Pattern NOT_A_WORD = Pattern.compile("[^\\p{L}\\p{N}]+");
    private static final Pattern KAZAKH_LETTER = Pattern.compile("[әіңғүұқөһ]");
    private static final Pattern CYRILLIC = Pattern.compile("\\p{IsCyrillic}+");

    private static final Set<String> STOP_WORDS = Set.of("и", "в", "во", "на", "с", "со", "для", "от", "по", "из", "к", "у", "о", "об", "а", "но",
            "или", "за", "до", "не", "без", "при", "про", "под", "над", "нужен", "нужна", "нужно", "нужны", "купить", "куплю", "ищу", "ищем",
            "надо", "хочу", "хотим", "есть", "где", "опт", "оптом", "оптовый", "оптовая", "оптовые", "розница", "заказ", "заказать",
            "поставщик", "поставщика", "поставка", "свежий", "свежая", "свежие", "свежее", "алматы", "керек", "қажет", "сатып", "алу",
            "және", "мен", "үшін", "бар", "қайда", "оптомен", "көтерме");

    /** The endings cut from a Russian word, the longest first. */
    private static final List<String> SUFFIXES = List.of("ыми", "ими", "ого", "его", "ому", "ему", "ами", "ями", "ией", "ых", "их", "ую", "юю",
            "ая", "яя", "ое", "ее", "ые", "ие", "ый", "ий", "ой", "ем", "ом", "ам", "ям", "ах", "ях", "ов", "ев", "ей", "ию", "ия", "ью", "ья",
            "ье", "у", "ю", "а", "я", "ы", "и", "е", "о", "ь", "й").stream()
            .sorted(Comparator.comparingInt(String::length).reversed().thenComparing(Comparator.naturalOrder())).toList();

    private static final int MIN_STEM = 3;

    private QueryNormalizer() {
    }

    /** Lower case, {@code ё} as {@code е}, no quantities, words separated by one space. */
    public static String normalize(String text) {
        if (text == null) {
            return "";
        }
        String lower = text.toLowerCase(Locale.ROOT).replace('ё', 'е');
        String withoutQuantities = QUANTITY.matcher(lower).replaceAll(" ");
        return NOT_A_WORD.matcher(withoutQuantities).replaceAll(" ").strip();
    }

    /** The words of the text without stop words and without one-letter words, not stemmed. */
    public static List<String> words(String text) {
        List<String> words = new ArrayList<>();
        for (String word : normalize(text).split(" ")) {
            if (word.length() >= 2 && !STOP_WORDS.contains(word)) {
                words.add(word);
            }
        }
        return words;
    }

    /** The stems of the words of the text, in order, with repeats. */
    public static List<String> stems(String text) {
        return words(text).stream().map(QueryNormalizer::stem).toList();
    }

    /** A Russian word without its ending; a Kazakh word, a short word and a non-Cyrillic word as they are. */
    public static String stem(String word) {
        if (word.length() < 4 || !CYRILLIC.matcher(word).matches() || KAZAKH_LETTER.matcher(word).find()) {
            return word;
        }
        for (String suffix : SUFFIXES) {
            if (word.endsWith(suffix) && word.length() - suffix.length() >= MIN_STEM) {
                return word.substring(0, word.length() - suffix.length());
            }
        }
        return word;
    }

    /** Whether two stems name the same thing: equal, or one begins with the other and both have at least four letters. */
    public static boolean sameStem(String a, String b) {
        if (a.equals(b)) {
            return true;
        }
        return Math.min(a.length(), b.length()) >= 4 && (a.startsWith(b) || b.startsWith(a));
    }
}
