package kz.optibuy.catalog.imports;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import kz.optibuy.shared.api.InvalidValueException;
import kz.optibuy.shared.measure.MeasureUnit;
import kz.optibuy.shared.measure.PackKind;
import kz.optibuy.shared.measure.PackSpec;
import kz.optibuy.shared.measure.Quantity;

/**
 * Reads the free text of a pack that suppliers write: «6х1 л», «6 x 1л», «ящик 12 х 0,5 л», «мешок 25 кг», «1 кг»,
 * «500 мл», «10 шт», «пучок». Only what is plainly there is read; a text that is not understood is
 * {@link Result#unparsed()} and the row asks a person, nothing is guessed.
 * <p>
 * Without a word for the form: {@code N x V unit} is a crate (a bundle of several items), a single quantity of mass or
 * volume is a pack, a single piece is a piece. The kind says nothing about the contents (D-16).
 */
public final class PackText {

    /** A pack, or why there is none: the text holds a unit that is not known ({@code unitUnknown}) or is not a pack. */
    public record Result(PackSpec pack, boolean unitUnknown) {

        static Result of(PackSpec pack) {
            return new Result(pack, false);
        }

        static Result unparsed() {
            return new Result(null, false);
        }

        static Result unknownUnit() {
            return new Result(null, true);
        }
    }

    private static final int MAX_LABEL = 100;

    private static final String NUMBER = "(\\d+(?:\\.\\d+)?)";
    private static final String WORD = "([a-zа-я]+\\.?)";
    /** «12 х 1 л», «12 бут. x 0.5 л», «12 по 1 л». */
    private static final Pattern MULTI = Pattern.compile("^(?:" + WORD + "\\s*)?(\\d+)\\s*(?:" + WORD + "\\s*)?(?:x|по)\\s*" + NUMBER
            + "\\s*" + WORD + "?$");
    /** «мешок 25 кг», «1 кг», «500 мл», «ящик 6 кг». */
    private static final Pattern SINGLE = Pattern.compile("^(?:" + WORD + "\\s*)?" + NUMBER + "\\s*" + WORD + "?$");
    /** «пучок», «шт»: a unit with no number. */
    private static final Pattern BARE_WORD = Pattern.compile("^" + WORD + "$");

    private static final Map<String, MeasureUnit> UNITS = Map.ofEntries(
            Map.entry("л", MeasureUnit.L), Map.entry("l", MeasureUnit.L), Map.entry("lt", MeasureUnit.L),
            Map.entry("литр", MeasureUnit.L), Map.entry("литра", MeasureUnit.L), Map.entry("литров", MeasureUnit.L),
            Map.entry("мл", MeasureUnit.ML), Map.entry("ml", MeasureUnit.ML), Map.entry("миллилитр", MeasureUnit.ML),
            Map.entry("кг", MeasureUnit.KG), Map.entry("kg", MeasureUnit.KG), Map.entry("килограмм", MeasureUnit.KG),
            Map.entry("кило", MeasureUnit.KG),
            Map.entry("г", MeasureUnit.G), Map.entry("гр", MeasureUnit.G), Map.entry("g", MeasureUnit.G),
            Map.entry("грамм", MeasureUnit.G), Map.entry("грамма", MeasureUnit.G), Map.entry("граммов", MeasureUnit.G),
            Map.entry("шт", MeasureUnit.PCS), Map.entry("штука", MeasureUnit.PCS), Map.entry("штук", MeasureUnit.PCS),
            Map.entry("штуки", MeasureUnit.PCS), Map.entry("pcs", MeasureUnit.PCS), Map.entry("pc", MeasureUnit.PCS),
            Map.entry("пучок", MeasureUnit.BUNCH), Map.entry("пуч", MeasureUnit.BUNCH), Map.entry("пучка", MeasureUnit.BUNCH),
            Map.entry("связка", MeasureUnit.BUNDLE), Map.entry("связок", MeasureUnit.BUNDLE));

    private static final Map<String, PackKind> KINDS = Map.ofEntries(
            Map.entry("ящик", PackKind.CRATE), Map.entry("ящ", PackKind.CRATE),
            Map.entry("короб", PackKind.BOX), Map.entry("коробка", PackKind.BOX), Map.entry("кор", PackKind.BOX),
            Map.entry("box", PackKind.BOX),
            Map.entry("мешок", PackKind.BAG), Map.entry("мешка", PackKind.BAG), Map.entry("меш", PackKind.BAG),
            Map.entry("bag", PackKind.BAG),
            Map.entry("бутылка", PackKind.BOTTLE), Map.entry("бут", PackKind.BOTTLE), Map.entry("бутылок", PackKind.BOTTLE),
            Map.entry("бутылки", PackKind.BOTTLE),
            Map.entry("банка", PackKind.JAR), Map.entry("банок", PackKind.JAR), Map.entry("банки", PackKind.JAR),
            Map.entry("пачка", PackKind.PACK), Map.entry("упаковка", PackKind.PACK), Map.entry("упак", PackKind.PACK),
            Map.entry("уп", PackKind.PACK), Map.entry("пакет", PackKind.PACK), Map.entry("pack", PackKind.PACK),
            Map.entry("пучок", PackKind.BUNCH), Map.entry("связка", PackKind.BUNDLE));

    private PackText() {
    }

    /** The unit named by a word of a price list («кг», «литр», «шт»), or empty. */
    public static Optional<MeasureUnit> unit(String word) {
        return Optional.ofNullable(UNITS.get(stripDot(word)));
    }

    /** The form of a package named by a word («мешок», «ящик»), or empty. */
    public static Optional<PackKind> kind(String word) {
        return Optional.ofNullable(KINDS.get(stripDot(word)));
    }

    public static Result parse(String text) {
        if (text == null || text.isBlank()) {
            return Result.unparsed();
        }
        String normalized = normalize(text);
        try {
            Matcher multi = MULTI.matcher(normalized);
            if (multi.matches()) {
                return fromMulti(text, multi);
            }
            Matcher single = SINGLE.matcher(normalized);
            if (single.matches()) {
                return fromSingle(text, single);
            }
            Matcher bare = BARE_WORD.matcher(normalized);
            if (bare.matches()) {
                return fromBareWord(text, stripDot(bare.group(1)));
            }
        } catch (InvalidValueException | NumberFormatException outOfLimits) {
            return Result.unparsed();
        }
        return Result.unparsed();
    }

    private static Result fromMulti(String original, Matcher match) {
        // the word after the count names the items («12 бут. по 1 л»), only the one in front names the form of the pack
        String kindWord = match.group(1);
        PackKind kind = kindWord == null ? PackKind.CRATE : kind(kindWord).orElse(null);
        if (kind == null && kindWord != null && unit(kindWord).isPresent()) {
            return Result.unparsed();
        }
        int count = Integer.parseInt(match.group(2));
        String unitWord = match.group(5);
        if (unitWord == null) {
            return Result.unparsed();
        }
        MeasureUnit unit = unit(unitWord).orElse(null);
        if (unit == null) {
            return Result.unknownUnit();
        }
        return Result.of(spec(kind == null ? PackKind.CRATE : kind, count, new BigDecimal(match.group(4)), unit, original));
    }

    private static Result fromSingle(String original, Matcher match) {
        String kindWord = match.group(1);
        BigDecimal value = new BigDecimal(match.group(2));
        String unitWord = match.group(3);
        if (unitWord == null) {
            return Result.unparsed();
        }
        MeasureUnit unit = unit(unitWord).orElse(null);
        if (unit == null) {
            return kind(unitWord).isPresent() ? Result.unparsed() : Result.unknownUnit();
        }
        PackKind kind;
        if (kindWord != null) {
            kind = kind(kindWord).orElse(null);
            if (kind == null) {
                return Result.unparsed();
            }
        } else if (unit == MeasureUnit.PCS && value.compareTo(BigDecimal.ONE) == 0) {
            kind = PackKind.PIECE;
        } else {
            kind = PackKind.PACK;
        }
        return Result.of(spec(kind, 1, value, unit, original));
    }

    private static Result fromBareWord(String original, String word) {
        MeasureUnit unit = UNITS.get(word);
        if (unit == MeasureUnit.PCS) {
            return Result.of(spec(PackKind.PIECE, 1, BigDecimal.ONE, unit, original));
        }
        if (unit == MeasureUnit.BUNCH) {
            return Result.of(spec(PackKind.BUNCH, 1, BigDecimal.ONE, unit, original));
        }
        if (unit == MeasureUnit.BUNDLE) {
            return Result.of(spec(PackKind.BUNDLE, 1, BigDecimal.ONE, unit, original));
        }
        return Result.unparsed();
    }

    private static PackSpec spec(PackKind kind, int count, BigDecimal value, MeasureUnit unit, String original) {
        String label = original.strip().replaceAll("\\s+", " ");
        return new PackSpec(kind, count, new Quantity(value, unit), label.length() > MAX_LABEL ? null : label);
    }

    /** Lower case, {@code ё} as {@code е}, a decimal point, one {@code x} for «х», «×», «*», single spaces. */
    static String normalize(String text) {
        String lower = text.toLowerCase(Locale.ROOT).replace('ё', 'е').replace(' ', ' ').strip();
        String point = lower.replaceAll("(\\d)\\s*,\\s*(\\d)", "$1.$2");
        // «6х1»: the Cyrillic х between a digit and what follows is a multiplication sign, a «х» in a word is not
        String times = point.replaceAll("(?<=\\d)\\s*[хx×*]\\s*(?=\\d)", " x ").replaceAll("(?<=\\d)\\s+[хx×*]\\s+(?=\\d)", " x ");
        return times.replaceAll("\\s+", " ").replaceAll("\\s*\\.\\s*$", "").replaceAll("(?<=\\d)\\s+(?=[a-zа-я])", " ").strip();
    }

    private static String stripDot(String word) {
        return word == null ? "" : word.toLowerCase(Locale.ROOT).replace('ё', 'е').replaceAll("\\.$", "");
    }
}
