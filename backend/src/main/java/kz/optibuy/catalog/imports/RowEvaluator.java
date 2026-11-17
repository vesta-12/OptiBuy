package kz.optibuy.catalog.imports;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import kz.optibuy.catalog.imports.RowIssue.Code;
import kz.optibuy.catalog.imports.RowIssue.Severity;
import kz.optibuy.shared.measure.PackSpec;
import kz.optibuy.shared.measure.Price;
import kz.optibuy.shared.measure.PriceBasis;

/**
 * Judges a row from what is known of it: the issues, the status, what publication would do. It is run again after every
 * edit, so a row never keeps a verdict about values that have changed. Nothing here touches the database.
 * <p>
 * A row is {@code ERROR} while any issue is an error, {@code EXCLUDED} when a person (or a duplicate) took it out,
 * {@code WARNING} when only warnings are left and {@code VALID} when there are none. {@code PRICE_MISSING} is an error until the
 * user accepts it as «цена по запросу», and then it is a warning that is published with an unknown price.
 */
public final class RowEvaluator {

    /** A price above this is more likely a mistake than a price (a warning to look at, not a block). */
    static final BigDecimal SUSPICIOUS_ABOVE = new BigDecimal("10000000");

    public static final String STATUS_VALID = "VALID";
    public static final String STATUS_WARNING = "WARNING";
    public static final String STATUS_ERROR = "ERROR";
    public static final String STATUS_EXCLUDED = "EXCLUDED";

    public static final String ACTION_CREATE = "CREATE";
    public static final String ACTION_UPDATE = "UPDATE";
    public static final String ACTION_SKIP = "SKIP";

    /**
     * @param status {@code VALID | WARNING | ERROR | EXCLUDED}
     * @param action {@code CREATE | UPDATE | SKIP}; only a row that is published can create or update an offer
     * @param existingOfferId the offer that {@code UPDATE} changes, else {@code null}
     */
    public record Verdict(String status, List<RowIssue> issues, String action, UUID existingOfferId) {

        public Verdict {
            issues = List.copyOf(issues);
        }

        public boolean publishable(boolean acknowledged) {
            return STATUS_VALID.equals(status) || STATUS_WARNING.equals(status) && acknowledged;
        }
    }

    private RowEvaluator() {
    }

    /**
     * @param excluded the row was taken out of the import by a person, or by the check for duplicates
     * @param acknowledged a person has seen the warnings and accepts them (and a missing price as «по запросу»)
     * @param existingOfferId the offer of the supplier that the row would change, if there is one
     */
    public static Verdict evaluate(ParsedRow parsed, MatchInfo match, boolean excluded, boolean acknowledged,
            UUID existingOfferId) {
        List<RowIssue> issues = new ArrayList<>();
        issues.addAll(parsed.notes());
        addPriceIssues(parsed, acknowledged, issues);
        addPackIssues(parsed, issues);
        if (parsed.categoryId() == null && issues.stream().noneMatch(issue -> issue.code() == Code.CATEGORY_UNKNOWN)) {
            issues.add(RowIssue.of(Code.CATEGORY_UNKNOWN, "categoryId", null));
        }
        if (parsed.duplicateOf() != null) {
            issues.add(RowIssue.of(Code.DUPLICATE_ROW, null, String.valueOf(parsed.duplicateOf())));
        }
        if (match != null && match.uncertain()) {
            issues.add(RowIssue.of(Code.MATCH_UNCERTAIN, null, null));
        }

        boolean error = issues.stream().anyMatch(issue -> severity(issue, parsed, acknowledged) == Severity.ERROR);
        boolean warning = !issues.isEmpty();
        String status = excluded ? STATUS_EXCLUDED : error ? STATUS_ERROR : warning ? STATUS_WARNING : STATUS_VALID;
        if (STATUS_EXCLUDED.equals(status) || STATUS_ERROR.equals(status)) {
            return new Verdict(status, issues, ACTION_SKIP, null);
        }
        boolean update = existingOfferId != null && !parsed.preferCreate();
        return new Verdict(status, issues, update ? ACTION_UPDATE : ACTION_CREATE, update ? existingOfferId : null);
    }

    /** What an issue weighs on this row. */
    public static Severity severity(RowIssue issue, ParsedRow parsed, boolean acknowledged) {
        return switch (issue.code()) {
            case PRICE_MISSING -> acknowledged ? Severity.WARNING : Severity.ERROR;
            case PRICE_NOT_NUMBER, PACK_UNPARSED, UNIT_UNKNOWN, CATEGORY_UNKNOWN -> Severity.ERROR;
            // with an argument the basis cannot apply to the pack at all; without one it is only not said, and a person may accept the default
            case PRICE_BASIS_AMBIGUOUS -> issue.argument() != null || parsed.pack() == null || parsed.price() == null
                    ? Severity.ERROR : Severity.WARNING;
            case VALUE_SUSPICIOUS -> suspiciousIsError(issue, parsed) ? Severity.ERROR : Severity.WARNING;
            case DUPLICATE_ROW, MATCH_UNCERTAIN -> Severity.WARNING;
        };
    }

    /** A price above the limit only asks to be looked at; everything else suspicious (no price above zero, no title) blocks. */
    private static boolean suspiciousIsError(RowIssue issue, ParsedRow parsed) {
        if (!"price".equals(issue.field())) {
            return true;
        }
        return parsed.price() == null || !parsed.price().isKnown() || parsed.price().amount().amount().compareTo(SUSPICIOUS_ABOVE) <= 0;
    }

    private static void addPriceIssues(ParsedRow parsed, boolean acknowledged, List<RowIssue> issues) {
        Price price = parsed.price();
        boolean noteAboutPrice = parsed.notes().stream().anyMatch(note -> "price".equals(note.field()));
        if (price == null) {
            if (!noteAboutPrice) {
                issues.add(RowIssue.of(Code.PRICE_NOT_NUMBER, "price", parsed.priceText()));
            }
            return;
        }
        if (!price.isKnown()) {
            issues.add(RowIssue.of(Code.PRICE_MISSING, "price", null));
            return;
        }
        BigDecimal amount = price.amount().amount();
        if (amount.signum() <= 0 && !noteAboutPrice) {
            issues.add(RowIssue.of(Code.VALUE_SUSPICIOUS, "price", amount.toPlainString()));
        } else if (amount.compareTo(SUSPICIOUS_ABOVE) > 0) {
            issues.add(RowIssue.of(Code.VALUE_SUSPICIOUS, "price", amount.toPlainString()));
        }
    }

    private static void addPackIssues(ParsedRow parsed, List<RowIssue> issues) {
        PackSpec pack = parsed.pack();
        boolean unitNote = parsed.notes().stream().anyMatch(note -> note.code() == Code.UNIT_UNKNOWN && "pack".equals(note.field()));
        if (pack == null) {
            if (!unitNote) {
                issues.add(RowIssue.of(Code.PACK_UNPARSED, "pack", null));
            }
            return;
        }
        Price price = parsed.price();
        if (price != null && !basisFits(price.per(), pack)) {
            issues.add(RowIssue.of(Code.PRICE_BASIS_AMBIGUOUS, "price", price.per().name()));
        }
    }

    /** A price per litre fits a pack of litres or millilitres; per piece fits only a pack counted in pieces; per pack fits all. */
    public static boolean basisFits(PriceBasis per, PackSpec pack) {
        return per.unit().map(unit -> unit.isConvertibleTo(pack.content().unit())).orElse(true);
    }
}
