package kz.optibuy.catalog.imports;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

import kz.optibuy.catalog.persistence.Offer.Availability;
import kz.optibuy.shared.api.InvalidValueException;
import kz.optibuy.shared.measure.MeasureUnit;
import kz.optibuy.shared.measure.PriceBasis;
import kz.optibuy.shared.money.Money;

/**
 * Reads the single cells of a price list: a price, what it is for, availability, a name to compare. A cell that is not
 * understood is never turned into a value: a price that is not a number is {@link PriceCell#notANumber}, an empty one is
 * {@link PriceCell#missing}, never zero.
 */
public final class CellParsers {

    /** The cell of a price: its state, and the amount when it is a number. */
    public record PriceCell(State state, Money amount) {

        public enum State { AMOUNT, MISSING, NOT_A_NUMBER }

        public static PriceCell missing() {
            return new PriceCell(State.MISSING, null);
        }

        public static PriceCell notANumber() {
            return new PriceCell(State.NOT_A_NUMBER, null);
        }
    }

    /** What the price is for, as the cell says it: a basis, empty for an empty cell, or {@code unknown} for a word that is not known. */
    public record BasisCell(PriceBasis basis, boolean unknown) {
    }

    private static final Pattern ONLY_NUMBER = Pattern.compile("[+-]?\\d+(?:[.,]\\d+)*");
    private static final Pattern MISSING_MARK = Pattern.compile("[-–—]+|н/д|нет|n/a|null|none");
    private static final Pattern CURRENCY = Pattern.compile("(?iu)(?:₸|тг\\.?|тенге|kzt|т\\.)");

    private CellParsers() {
    }

    /** A name for comparing: lower case, {@code ё} as {@code е}, spaces collapsed. */
    public static String normalizeName(String text) {
        return text == null ? "" : text.toLowerCase(Locale.ROOT).replace('ё', 'е').replace(' ', ' ').strip()
                .replaceAll("\\s+", " ");
    }

    /**
     * «9600», «9 600,50», «9,600.50», «1 250 ₸». With one separator and three digits after it the separator is a
     * thousands sign («9.600» is 9600); a price with more than two decimals is not a price in tenge and is refused rather
     * than rounded.
     */
    public static PriceCell price(String text) {
        if (text == null || text.isBlank()) {
            return PriceCell.missing();
        }
        String stripped = CURRENCY.matcher(text).replaceAll("").replace(' ', ' ').replace(" ", " ").strip();
        if (stripped.isEmpty() || MISSING_MARK.matcher(stripped.toLowerCase(Locale.ROOT)).matches()) {
            return PriceCell.missing();
        }
        String compact = stripped.replaceAll("\\s+", "");
        if (!ONLY_NUMBER.matcher(compact).matches()) {
            return PriceCell.notANumber();
        }
        BigDecimal value = decimal(compact);
        if (value == null) {
            return PriceCell.notANumber();
        }
        try {
            return new PriceCell(PriceCell.State.AMOUNT, Money.of(value, Money.KZT));
        } catch (InvalidValueException tooFineOrTooLarge) {
            return PriceCell.notANumber();
        }
    }

    private static BigDecimal decimal(String compact) {
        String sign = compact.startsWith("-") ? "-" : "";
        String digits = compact.replaceFirst("^[+-]", "");
        int lastComma = digits.lastIndexOf(',');
        int lastDot = digits.lastIndexOf('.');
        int separator = Math.max(lastComma, lastDot);
        String whole;
        String fraction = "";
        if (separator < 0) {
            whole = digits;
        } else {
            String tail = digits.substring(separator + 1);
            String head = digits.substring(0, separator);
            boolean singleSeparator = head.indexOf(',') < 0 && head.indexOf('.') < 0;
            boolean mixed = lastComma >= 0 && lastDot >= 0;
            if (tail.length() == 3 && singleSeparator && !mixed && !head.equals("0")) {
                whole = head + tail;
            } else if (mixed || singleSeparator) {
                whole = head.replaceAll("[.,]", "");
                fraction = tail;
            } else {
                // 1.250.000: every separator is a thousands sign
                whole = digits.replaceAll("[.,]", "");
            }
        }
        try {
            return new BigDecimal(sign + whole + (fraction.isEmpty() ? "" : "." + fraction));
        } catch (NumberFormatException notANumber) {
            return null;
        }
    }

    /**
     * What the cell says the price is for: «упак», «за упаковку», «короб», «ящик» are a pack, «кг», «л», «шт», «за кг» a
     * unit. An empty cell has no basis; a word that is not known is {@code unknown}.
     */
    public static Optional<BasisCell> basis(String text) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        String word = normalizeName(text).replaceFirst("^(?:цена\\s+)?за\\s+", "").replaceAll("[.,;:]+$", "")
                .replaceFirst("^1\\s+", "").strip();
        if (word.matches("(?:упаковк\\p{L}*|упак|уп|пачк\\p{L}*|коробк\\p{L}*|короб|кор|ящик\\p{L}*|мешок|мешк\\p{L}*|пакет\\p{L}*|pack|box|bag|набор)")) {
            return Optional.of(new BasisCell(PriceBasis.PACK, false));
        }
        Optional<MeasureUnit> unit = PackText.unit(word);
        if (unit.isPresent()) {
            return Optional.of(new BasisCell(PriceBasis.of(unit.get()), false));
        }
        if (PackText.kind(word).isPresent()) {
            return Optional.of(new BasisCell(PriceBasis.PACK, false));
        }
        if (word.matches("(?:бутылк\\p{L}*|банк\\p{L}*|штук\\p{L}*)")) {
            return Optional.of(new BasisCell(PriceBasis.PCS, false));
        }
        return Optional.of(new BasisCell(null, true));
    }

    /**
     * «в наличии», «есть», «да», a number above zero: in stock; «нет», «0», «отсутствует»: not; everything else (an empty
     * cell, «под заказ», any other text) is not known. Availability is never assumed.
     */
    public static Availability availability(String text) {
        if (text == null || text.isBlank()) {
            return Availability.UNKNOWN;
        }
        String word = normalizeName(text);
        if (word.matches("(?:в наличии|в нал\\.?|есть|да|yes|true|\\+|бар|в наличие|наличие)")) {
            return Availability.CONFIRMED;
        }
        if (word.matches("(?:нет|нет в наличии|отсутствует|закончился|распродано|жоқ|no|false|-)")) {
            return Availability.ABSENT;
        }
        if (ONLY_NUMBER.matcher(word.replaceAll("\\s+", "")).matches()) {
            BigDecimal number = decimal(word.replaceAll("\\s+", ""));
            if (number != null) {
                return number.signum() > 0 ? Availability.CONFIRMED : Availability.ABSENT;
            }
        }
        return Availability.UNKNOWN;
    }
}
