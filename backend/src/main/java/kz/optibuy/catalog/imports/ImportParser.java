package kz.optibuy.catalog.imports;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import kz.optibuy.catalog.imports.CellParsers.BasisCell;
import kz.optibuy.catalog.imports.CellParsers.PriceCell;
import kz.optibuy.catalog.imports.ColumnMapping.AttributeColumn;
import kz.optibuy.catalog.imports.ColumnMapping.PricePer;
import kz.optibuy.catalog.imports.RowIssue.Code;
import kz.optibuy.catalog.imports.TableReader.Table;
import kz.optibuy.catalog.persistence.Offer.Availability;
import kz.optibuy.catalog.persistence.Product.StoredAttribute;
import kz.optibuy.shared.api.InvalidValueException;
import kz.optibuy.shared.measure.MeasureUnit;
import kz.optibuy.shared.measure.PackKind;
import kz.optibuy.shared.measure.PackSpec;
import kz.optibuy.shared.measure.Price;
import kz.optibuy.shared.measure.PriceBasis;
import kz.optibuy.shared.measure.Quantity;

/**
 * Turns a table into rows: which row is the header, which column is what, and what the system understood of each line.
 * It knows nothing of the database; matching to products and to existing offers is done after it.
 * <p>
 * Rules that do not bend: an empty price is "no price", never 0; the price stays for what the file says it is for (a
 * price per box is {@code PACK}, it is never divided into a price per piece); what is not understood is an issue of the
 * row, never a guess.
 */
public final class ImportParser {

    static final int MAX_TITLE = 300;
    static final int MAX_SKU = 100;
    static final int MAX_BRAND = 200;
    private static final int MAX_SAMPLES = 3;
    private static final int SAMPLE_ROWS = 50;
    private static final int MAX_ATTRIBUTE_VALUE = 200;
    private static final Pattern ATTRIBUTE_KEY = Pattern.compile("[a-z][a-z0-9_]{0,63}");

    /** One line of the file that holds something, with what was understood of it. {@code rowNumber} counts from 1 in the file. */
    public record Line(int rowNumber, Map<String, String> raw, ParsedRow parsed) {
    }

    /**
     * @param headerRow the number of the header row, from 1; {@code null} when the file has no rows
     * @param mapping the mapping that was used or proposed; {@code null} when none could be proposed
     * @param lines empty while the mapping is missing
     */
    public record Outcome(List<String> sheets, String sheet, Integer headerRow, List<ColumnInfo> columns,
            ColumnMapping mapping, List<Line> lines) {
    }

    private ImportParser() {
    }

    /**
     * @param headerRowNumber the header row from 1, or {@code null} to find it
     * @param mapping the confirmed mapping, or {@code null} to propose one
     * @param categories the categories that may be chosen, by label (see {@code CategoryDirectory#selectableByLabel})
     * @throws ImportFileException {@code TOO_MANY_ROWS} when the file holds more lines than a price list may
     */
    public static Outcome parse(Table table, Integer headerRowNumber, ColumnMapping mapping, Map<String, UUID> categories)
            throws ImportFileException {
        List<List<String>> rows = table.rows();
        int headerIndex = headerRowNumber == null ? HeaderMapper.detectHeaderRow(rows) : headerRowNumber - 1;
        if (headerIndex < 0 || headerIndex >= rows.size()) {
            throw new ImportFileException("EMPTY_FILE", "The header row is not in the file");
        }
        List<String> headers = rows.get(headerIndex);
        List<ColumnInfo> columns = columns(rows, headerIndex);
        ColumnMapping used = mapping != null ? mapping : HeaderMapper.suggest(headers).orElse(null);
        if (used == null) {
            return new Outcome(table.sheets(), table.sheet(), headerIndex + 1, columns, null, List.of());
        }
        return new Outcome(table.sheets(), table.sheet(), headerIndex + 1, columns, used,
                lines(rows, headerIndex, columns, used, categories));
    }

    private static List<ColumnInfo> columns(List<List<String>> rows, int headerIndex) {
        int width = 0;
        for (int i = headerIndex; i < Math.min(rows.size(), headerIndex + 1 + SAMPLE_ROWS); i++) {
            width = Math.max(width, rows.get(i).size());
        }
        List<ColumnInfo> columns = new ArrayList<>();
        for (int c = 0; c < width; c++) {
            Set<String> samples = new LinkedHashSet<>();
            for (int i = headerIndex + 1; i < Math.min(rows.size(), headerIndex + 1 + SAMPLE_ROWS) && samples.size() < MAX_SAMPLES; i++) {
                String value = cell(rows.get(i), c);
                if (!value.isEmpty()) {
                    samples.add(value);
                }
            }
            columns.add(new ColumnInfo(c, cell(rows.get(headerIndex), c), List.copyOf(samples)));
        }
        return columns;
    }

    private static List<Line> lines(List<List<String>> rows, int headerIndex, List<ColumnInfo> columns, ColumnMapping mapping,
            Map<String, UUID> categories) throws ImportFileException {
        List<String> keys = rawKeys(columns);
        List<Line> lines = new ArrayList<>();
        Map<String, Integer> seen = new HashMap<>();
        for (int i = headerIndex + 1; i < rows.size(); i++) {
            List<String> cells = rows.get(i);
            if (cells.stream().allMatch(String::isBlank)) {
                continue;
            }
            if (lines.size() >= TableReader.MAX_DATA_ROWS) {
                throw new ImportFileException("TOO_MANY_ROWS", "More than " + TableReader.MAX_DATA_ROWS + " rows");
            }
            Map<String, String> raw = new LinkedHashMap<>();
            for (int c = 0; c < keys.size(); c++) {
                raw.put(keys.get(c), cell(cells, c));
            }
            ParsedRow parsed = parseRow(cells, mapping, categories);
            String duplicateKey = duplicateKey(parsed);
            Integer first = duplicateKey == null ? null : seen.putIfAbsent(duplicateKey, i + 1);
            lines.add(new Line(i + 1, raw, first == null ? parsed : parsed.withDuplicateOf(first)));
        }
        return lines;
    }

    /** The header text names the column in {@code raw}; an empty or repeated header is numbered so that no cell is lost. */
    private static List<String> rawKeys(List<ColumnInfo> columns) {
        List<String> keys = new ArrayList<>();
        Set<String> taken = new LinkedHashSet<>();
        for (ColumnInfo column : columns) {
            String base = column.header().isBlank() ? "Колонка " + (column.index() + 1) : column.header();
            String key = base;
            int n = 2;
            while (!taken.add(key)) {
                key = base + " (" + n++ + ")";
            }
            keys.add(key);
        }
        return keys;
    }

    /** The same article, or without one the same name and pack. */
    private static String duplicateKey(ParsedRow parsed) {
        if (parsed.sku() != null) {
            return "sku:" + parsed.sku().toLowerCase(java.util.Locale.ROOT);
        }
        if (parsed.title() == null) {
            return null;
        }
        return "title:" + CellParsers.normalizeName(parsed.title()) + "|" + (parsed.pack() == null ? ""
                : parsed.pack().kind() + "/" + parsed.pack().innerCount() + "/" + parsed.pack().content());
    }

    // ------------------------------------------------------------------------------------------------- one row

    static ParsedRow parseRow(List<String> cells, ColumnMapping mapping, Map<String, UUID> categories) {
        List<RowIssue> notes = new ArrayList<>();

        String title = collapsed(cell(cells, mapping.title()));
        if (title.isEmpty()) {
            notes.add(RowIssue.of(Code.VALUE_SUSPICIOUS, "title", null));
        } else if (title.length() > MAX_TITLE) {
            notes.add(RowIssue.of(Code.VALUE_SUSPICIOUS, "title", null));
        }
        String sku = optional(cells, mapping.sku());
        if (sku != null && sku.length() > MAX_SKU) {
            notes.add(RowIssue.of(Code.VALUE_SUSPICIOUS, "sku", null));
            sku = null;
        }
        String brand = optional(cells, mapping.brand());
        if (brand != null && brand.length() > MAX_BRAND) {
            notes.add(RowIssue.of(Code.VALUE_SUSPICIOUS, "brand", null));
            brand = null;
        }

        UUID categoryId = null;
        String categoryText = optional(cells, mapping.category());
        if (categoryText != null) {
            categoryId = categories.get(CellParsers.normalizeName(categoryText));
            if (categoryId == null) {
                notes.add(RowIssue.of(Code.CATEGORY_UNKNOWN, "categoryId", categoryText));
            }
        }

        PackSpec pack = pack(cells, mapping, notes);

        PriceBasis basis = PriceBasis.PACK;
        boolean basisAssumed = false;
        PricePer pricePer = mapping.pricePer();
        if (pricePer != null && pricePer.fixed() != null) {
            Optional<PriceBasis> fixed = fixedBasis(pricePer.fixed());
            if (fixed.isPresent()) {
                basis = fixed.get();
            } else {
                notes.add(RowIssue.of(Code.UNIT_UNKNOWN, "price", pricePer.fixed()));
            }
        } else if (pricePer != null) {
            Optional<BasisCell> cellBasis = CellParsers.basis(cell(cells, pricePer.column()));
            if (cellBasis.isEmpty()) {
                basisAssumed = true;
            } else if (cellBasis.get().unknown()) {
                notes.add(RowIssue.of(Code.UNIT_UNKNOWN, "price", cell(cells, pricePer.column())));
            } else {
                basis = cellBasis.get().basis();
            }
        } else {
            basisAssumed = true;
        }

        String priceText = cell(cells, mapping.price());
        PriceCell priceCell = CellParsers.price(priceText);
        Price price = switch (priceCell.state()) {
            case MISSING -> Price.unknown(basis);
            case NOT_A_NUMBER -> null;
            case AMOUNT -> {
                if (priceCell.amount().isPositive()) {
                    yield Price.known(priceCell.amount(), basis);
                }
                // zero or below is not a price; it is not turned into "no price" either
                notes.add(RowIssue.of(Code.VALUE_SUSPICIOUS, "price", priceText));
                yield null;
            }
        };
        if (basisAssumed && price != null && price.isKnown()) {
            notes.add(RowIssue.of(Code.PRICE_BASIS_AMBIGUOUS, "price", null));
        }

        Availability availability = mapping.availability() == null ? Availability.UNKNOWN
                : CellParsers.availability(cell(cells, mapping.availability()));
        return new ParsedRow(title.isEmpty() ? null : title, brand, categoryId, pack, price, availability, sku,
                attributes(cells, mapping), priceText.isEmpty() ? null : priceText, null, false, notes);
    }

    private static Optional<PriceBasis> fixedBasis(String fixed) {
        try {
            return Optional.of(PriceBasis.valueOf(fixed));
        } catch (IllegalArgumentException unknown) {
            return Optional.empty();
        }
    }

    private static PackSpec pack(List<String> cells, ColumnMapping mapping, List<RowIssue> notes) {
        if (mapping.packText() != null) {
            String text = cell(cells, mapping.packText());
            PackText.Result result = PackText.parse(text);
            if (result.unitUnknown()) {
                notes.add(RowIssue.of(Code.UNIT_UNKNOWN, "pack", text));
            }
            return result.pack();
        }
        if (mapping.contentValue() != null && mapping.contentUnit() != null) {
            return packFromColumns(cells, mapping, notes);
        }
        return null;
    }

    private static PackSpec packFromColumns(List<String> cells, ColumnMapping mapping, List<RowIssue> notes) {
        String unitText = cell(cells, mapping.contentUnit());
        Optional<MeasureUnit> unit = PackText.unit(unitText);
        if (unit.isEmpty()) {
            if (!unitText.isEmpty()) {
                notes.add(RowIssue.of(Code.UNIT_UNKNOWN, "pack", unitText));
            }
            return null;
        }
        PriceCell value = CellParsers.price(cell(cells, mapping.contentValue()));
        PriceCell count = mapping.innerCount() == null ? null : CellParsers.price(cell(cells, mapping.innerCount()));
        try {
            BigDecimal content = value.amount() == null ? null : value.amount().amount();
            if (content == null || content.signum() <= 0) {
                return null;
            }
            int inner = 1;
            if (count != null) {
                if (count.amount() == null || count.amount().amount().stripTrailingZeros().scale() > 0) {
                    return null;
                }
                inner = count.amount().amount().intValueExact();
            }
            String kindText = mapping.packKind() == null ? "" : cell(cells, mapping.packKind());
            PackKind kind = PackText.kind(kindText).orElse(inner > 1 ? PackKind.CRATE : PackKind.PACK);
            return new PackSpec(kind, inner, new Quantity(content, unit.get()), null);
        } catch (InvalidValueException | ArithmeticException outOfLimits) {
            return null;
        }
    }

    private static List<StoredAttribute> attributes(List<String> cells, ColumnMapping mapping) {
        if (mapping.attributes() == null) {
            return List.of();
        }
        List<StoredAttribute> attributes = new ArrayList<>();
        Set<String> keys = new LinkedHashSet<>();
        for (AttributeColumn attribute : mapping.attributes()) {
            String value = cell(cells, attribute.column());
            if (!value.isEmpty() && value.length() <= MAX_ATTRIBUTE_VALUE && ATTRIBUTE_KEY.matcher(attribute.key()).matches()
                    && keys.add(attribute.key())) {
                attributes.add(new StoredAttribute(attribute.key(), value));
            }
        }
        return attributes;
    }

    // ------------------------------------------------------------------------------------------------- cells

    private static String cell(List<String> cells, Integer index) {
        return index == null || index < 0 || index >= cells.size() ? "" : cells.get(index).strip();
    }

    private static String optional(List<String> cells, Integer index) {
        String value = collapsed(cell(cells, index));
        return value.isEmpty() ? null : value;
    }

    private static String collapsed(String text) {
        return text.replaceAll("\\s+", " ").strip();
    }
}
