package kz.optibuy.catalog.service;


import java.math.BigDecimal;
import java.util.Map;
import java.util.function.Predicate;

import kz.optibuy.shared.measure.MeasureUnit;
import kz.optibuy.shared.measure.PackSpec;

/**
 * The article of an offer (D-32): made by the server from the title and the pack, never typed by the supplier and never
 * changed afterwards. {@code Сметана 20%} of {@code Ферма Алатау}, a box of 12 times 400 g, is
 * {@code SMETANA-20-FERMA-ALATAU-400G-X12}; without a brand it is {@code SMETANA-20-400G-X12}.
 * <p>
 * Only {@code A-Z}, {@code 0-9} and {@code -}, at most {@value #MAX_LENGTH} characters. When the supplier already has the
 * article, {@code -2}, {@code -3} and so on are added. The pack part is never cut off by a long title: the title is; a long brand is cut to its first characters.
 */
final class SkuGenerator {

    static final int MAX_LENGTH = 40;

    static final int MAX_BRAND_LENGTH = 12;

    private static final String FALLBACK_TITLE = "ITEM";

    /** Russian and Kazakh letters, in capitals as Latin letters. A letter that is not here and is not A-Z or 0-9 is a separator. */
    private static final Map<Character, String> LATIN = latin();

    private SkuGenerator() {
    }

    private static Map<Character, String> latin() {
        String[][] pairs = {
                {"а", "A"}, {"б", "B"}, {"в", "V"}, {"г", "G"}, {"д", "D"}, {"е", "E"}, {"ё", "E"}, {"ж", "ZH"},
                {"з", "Z"}, {"и", "I"}, {"й", "Y"}, {"к", "K"}, {"л", "L"}, {"м", "M"}, {"н", "N"}, {"о", "O"},
                {"п", "P"}, {"р", "R"}, {"с", "S"}, {"т", "T"}, {"у", "U"}, {"ф", "F"}, {"х", "KH"}, {"ц", "TS"},
                {"ч", "CH"}, {"ш", "SH"}, {"щ", "SCH"}, {"ъ", ""}, {"ы", "Y"}, {"ь", ""}, {"э", "E"}, {"ю", "YU"},
                {"я", "YA"},
                // Kazakh
                {"ә", "A"}, {"ғ", "G"}, {"қ", "K"}, {"ң", "N"}, {"ө", "O"}, {"ұ", "U"}, {"ү", "U"}, {"һ", "H"}, {"і", "I"}};
        Map<Character, String> map = new java.util.HashMap<>();
        for (String[] pair : pairs) {
            map.put(pair[0].charAt(0), pair[1]);
        }
        return Map.copyOf(map);
    }

    /**
     * @param taken says whether the supplier already has this article
     * @return an article that the supplier does not have
     */
    static String generate(String title, PackSpec pack, Predicate<String> taken) {
        return generate(title, null, pack, taken);
    }

    /**
     * @param brand the brand of the offer, or {@code null}: it goes between the title and the pack, at most
     *        {@value #MAX_BRAND_LENGTH} characters, and is left out when the title already names it
     */
    static String generate(String title, String brand, PackSpec pack, Predicate<String> taken) {
        String titlePart = withoutPackAmount(transliterate(title), pack);
        String brandPart = brandPart(brand, titlePart);
        String suffix = brandPart.isEmpty() ? packPart(pack) : brandPart + "-" + packPart(pack);
        if (titlePart.isEmpty()) {
            titlePart = FALLBACK_TITLE;
        }
        String base = join(titlePart, suffix, MAX_LENGTH);
        String candidate = base;
        for (int n = 2; taken.test(candidate); n++) {
            candidate = join(titlePart, suffix, MAX_LENGTH - ("-" + n).length()) + "-" + n;
        }
        return candidate;
    }

    /** The title in Latin capitals: letters and digits, words apart by one dash, no dash at either end. */
    static String transliterate(String title) {
        StringBuilder out = new StringBuilder();
        for (char letter : (title == null ? "" : title).toLowerCase(java.util.Locale.ROOT).toCharArray()) {
            String latin = LATIN.get(letter);
            if (latin != null) {
                out.append(latin);
            } else if (letter >= 'a' && letter <= 'z' || letter >= '0' && letter <= '9') {
                out.append(Character.toUpperCase(letter));
            } else {
                out.append('-');
            }
        }
        return trimDashes(out.toString().replaceAll("-+", "-"));
    }

    /** {@code Ферма Алатау} is {@code FERMA-ALATAU}; nothing when there is no brand or the title already has it. */
    static String brandPart(String brand, String titlePart) {
        String latin = transliterate(brand);
        if (latin.isEmpty() || ("-" + titlePart + "-").contains("-" + latin + "-")) {
            return "";
        }
        return latin.length() > MAX_BRAND_LENGTH ? trimDashes(latin.substring(0, MAX_BRAND_LENGTH)) : latin;
    }

    /** How a unit reads in a transliterated title: {@code л} is {@code L}, {@code шт} is {@code SHT}. */
    private static final Map<MeasureUnit, java.util.List<String>> UNIT_WORDS = Map.of(
            MeasureUnit.L, java.util.List.of("L"), MeasureUnit.ML, java.util.List.of("ML"),
            MeasureUnit.KG, java.util.List.of("KG"), MeasureUnit.G, java.util.List.of("G", "GR"),
            MeasureUnit.PCS, java.util.List.of("SHT"));

    /**
     * The title without the amount of one piece when the pack part says it anyway: {@code Сливки 33 % 1 л} in a box of
     * 12 × 1 l is {@code SLIVKI-33-1L-X12}, not {@code SLIVKI-33-1-L-1L-X12}.
     */
    static String withoutPackAmount(String titlePart, PackSpec pack) {
        BigDecimal value = pack.content().value().stripTrailingZeros();
        String number = (value.scale() < 0 ? value.setScale(0).toPlainString() : value.toPlainString()).replace('.', '-');
        String cleaned = titlePart;
        for (String word : UNIT_WORDS.getOrDefault(pack.content().unit(), java.util.List.of())) {
            cleaned = ("-" + cleaned + "-").replace("-" + number + "-" + word + "-", "-")
                    .replace("-" + number + word + "-", "-");
            cleaned = trimDashes(cleaned);
        }
        return cleaned;
    }

    /** {@code 400G-X12}: what is in one piece and how many pieces are in the pack. */
    static String packPart(PackSpec pack) {
        BigDecimal value = pack.content().value().stripTrailingZeros();
        String number = value.scale() < 0 ? value.setScale(0).toPlainString() : value.toPlainString();
        return (number.replace('.', '-') + pack.content().unit().name() + "-X" + pack.innerCount())
                .replaceAll("[^A-Z0-9-]", "");
    }

    /** The title, cut so that title, dash and suffix fit in {@code limit}; a suffix that does not fit alone is cut. */
    private static String join(String titlePart, String suffix, int limit) {
        int room = limit - suffix.length() - 1;
        if (room < 1) {
            return trimDashes((titlePart + "-" + suffix).substring(0, Math.min(limit, titlePart.length() + 1 + suffix.length())));
        }
        String cut = titlePart.length() > room ? trimDashes(titlePart.substring(0, room)) : titlePart;
        return cut.isEmpty() ? suffix : cut + "-" + suffix;
    }

    private static String trimDashes(String text) {
        int start = 0;
        int end = text.length();
        while (start < end && text.charAt(start) == '-') {
            start++;
        }
        while (end > start && text.charAt(end - 1) == '-') {
            end--;
        }
        return text.substring(start, end);
    }
}
