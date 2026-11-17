package kz.optibuy.catalog.imports;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.apache.poi.openxml4j.util.ZipSecureFile;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * Reads a price list as a table of text, whatever it was made in: CSV (UTF-8 with or without a BOM, else Windows-1251;
 * the delimiter {@code ;}, tab or {@code ,} is found from the first line) or XLSX.
 * <p>
 * The file is data. Nothing in it is run: a formula is never evaluated, only the value that the file already holds for
 * it is read, and macros are not loaded at all ({@code .xlsx} has none). The limits keep a hostile file small: rows,
 * columns, the length of a cell and the size of what a zip entry may unpack to.
 */
public final class TableReader {

    public static final int MAX_DATA_ROWS = 5000;
    /** Everything above the header and the empty lines count towards this; a file is not read past it. */
    static final int MAX_RAW_ROWS = 20_000;
    static final int MAX_COLUMNS = 100;
    static final int MAX_CELL_LENGTH = 1000;
    private static final long MAX_UNPACKED_ENTRY = 200L * 1024 * 1024;

    private static final Charset WINDOWS_1251 = Charset.forName("windows-1251");
    private static final byte[] ZIP_MAGIC = {'P', 'K', 3, 4};

    static {
        ZipSecureFile.setMaxEntrySize(MAX_UNPACKED_ENTRY);
        ZipSecureFile.setMinInflateRatio(0.005);
    }

    public enum Kind {
        CSV("text/csv"), XLSX("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

        private final String contentType;

        Kind(String contentType) {
            this.contentType = contentType;
        }

        public String contentType() {
            return contentType;
        }
    }

    /**
     * @param sheets the names of the sheets of a workbook; empty for CSV
     * @param sheet the sheet that was read; {@code null} for CSV
     * @param rows every row of the sheet, the empty ones too, so that the index of a row is its number minus one
     */
    public record Table(List<String> sheets, String sheet, List<List<String>> rows) {
    }

    private TableReader() {
    }

    /**
     * The kind of the file by its content and its name together: an {@code .xlsx} must be a zip, a {@code .csv} must be
     * text. Anything else is {@code null}.
     */
    public static Kind detect(String fileName, byte[] content) {
        String name = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
        boolean zip = startsWith(content, ZIP_MAGIC);
        if (name.endsWith(".xlsx")) {
            return zip ? Kind.XLSX : null;
        }
        if ((name.endsWith(".csv") || name.endsWith(".txt")) && !zip && isText(content)) {
            return Kind.CSV;
        }
        return null;
    }

    public static Table read(Kind kind, byte[] content, String requestedSheet) throws ImportFileException {
        Table table = kind == Kind.XLSX ? readWorkbook(content, requestedSheet) : readCsv(content);
        if (table.rows().stream().allMatch(row -> row.stream().allMatch(String::isBlank))) {
            throw new ImportFileException("EMPTY_FILE", "The file has no data");
        }
        return table;
    }

    // ------------------------------------------------------------------------------------------------- CSV

    static Table readCsv(byte[] content) throws ImportFileException {
        String text = decode(content);
        List<List<String>> rows = parseCsv(text, delimiterOf(text));
        return new Table(List.of(), null, rows);
    }

    static String decode(byte[] content) {
        int offset = content.length >= 3 && (content[0] & 0xFF) == 0xEF && (content[1] & 0xFF) == 0xBB
                && (content[2] & 0xFF) == 0xBF ? 3 : 0;
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(content, offset, content.length - offset)).toString();
        } catch (CharacterCodingException notUtf8) {
            return new String(content, offset, content.length - offset, WINDOWS_1251);
        }
    }

    /** The delimiter that the first non-empty line has most of (outside quotes): {@code ;}, tab or {@code ,}. */
    static char delimiterOf(String text) {
        int semicolons = 0;
        int tabs = 0;
        int commas = 0;
        boolean quoted = false;
        boolean seenText = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '"') {
                quoted = !quoted;
            } else if (!quoted && (c == '\n' || c == '\r')) {
                if (seenText) {
                    break;
                }
            } else if (!quoted) {
                seenText = seenText || !Character.isWhitespace(c);
                switch (c) {
                    case ';' -> semicolons++;
                    case '\t' -> tabs++;
                    case ',' -> commas++;
                    default -> { }
                }
            }
        }
        if (semicolons >= tabs && semicolons >= commas && semicolons > 0) {
            return ';';
        }
        return tabs > commas ? '\t' : ',';
    }

    static List<List<String>> parseCsv(String text, char delimiter) throws ImportFileException {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        boolean any = false;
        int length = text.length();
        for (int i = 0; i < length; i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < length && text.charAt(i + 1) == '"') {
                        cell.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    cell.append(c);
                }
            } else if (c == '"' && cell.toString().isBlank()) {
                quoted = true;
                cell.setLength(0);
                any = true;
            } else if (c == delimiter) {
                endCell(row, cell);
                any = true;
            } else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < length && text.charAt(i + 1) == '\n') {
                    i++;
                }
                endRow(rows, row, cell, any);
                any = false;
            } else {
                cell.append(c);
                any = true;
            }
        }
        if (any || !row.isEmpty()) {
            endRow(rows, row, cell, any);
        }
        return rows;
    }

    private static void endCell(List<String> row, StringBuilder cell) throws ImportFileException {
        if (row.size() >= MAX_COLUMNS) {
            throw new ImportFileException("TOO_MANY_COLUMNS", "More than " + MAX_COLUMNS + " columns");
        }
        row.add(clean(cell.toString()));
        cell.setLength(0);
    }

    private static void endRow(List<List<String>> rows, List<String> row, StringBuilder cell, boolean any)
            throws ImportFileException {
        if (any) {
            endCell(row, cell);
        }
        rows.add(List.copyOf(row));
        row.clear();
        cell.setLength(0);
        if (rows.size() > MAX_RAW_ROWS) {
            throw new ImportFileException("TOO_MANY_ROWS", "More than " + MAX_DATA_ROWS + " rows");
        }
    }

    // ------------------------------------------------------------------------------------------------- XLSX

    static Table readWorkbook(byte[] content, String requestedSheet) throws ImportFileException {
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(content))) {
            List<String> names = new ArrayList<>();
            for (int i = 0; i < workbook.getNumberOfSheets(); i++) {
                if (!workbook.isSheetHidden(i) && !workbook.isSheetVeryHidden(i)) {
                    names.add(workbook.getSheetName(i));
                }
            }
            if (names.isEmpty()) {
                throw new ImportFileException("EMPTY_FILE", "The workbook has no sheets");
            }
            String chosen = requestedSheet;
            if (chosen == null) {
                chosen = names.stream().filter(name -> hasData(workbook.getSheet(name))).findFirst().orElse(names.getFirst());
            } else if (!names.contains(chosen)) {
                throw new ImportFileException("SHEET_NOT_FOUND", "The workbook has no such sheet");
            }
            return new Table(List.copyOf(names), chosen, rowsOf(workbook.getSheet(chosen)));
        } catch (ImportFileException e) {
            throw e;
        } catch (IOException | RuntimeException unreadable) {
            throw new ImportFileException("UNREADABLE_FILE", "The workbook cannot be read");
        }
    }

    private static boolean hasData(Sheet sheet) {
        for (Row row : sheet) {
            for (Cell cell : row) {
                if (cell.getCellType() != CellType.BLANK) {
                    return true;
                }
            }
        }
        return false;
    }

    private static List<List<String>> rowsOf(Sheet sheet) throws ImportFileException {
        List<List<String>> rows = new ArrayList<>();
        DataFormatter dates = new DataFormatter(Locale.ROOT);
        for (Row row : sheet) {
            int index = row.getRowNum();
            if (index >= MAX_RAW_ROWS) {
                throw new ImportFileException("TOO_MANY_ROWS", "More than " + MAX_DATA_ROWS + " rows");
            }
            while (rows.size() < index) {
                rows.add(List.of());
            }
            int last = Math.min(row.getLastCellNum(), MAX_COLUMNS + 1);
            if (last > MAX_COLUMNS) {
                throw new ImportFileException("TOO_MANY_COLUMNS", "More than " + MAX_COLUMNS + " columns");
            }
            List<String> cells = new ArrayList<>();
            for (int c = 0; c < last; c++) {
                Cell cell = row.getCell(c);
                cells.add(cell == null ? "" : clean(valueOf(cell, dates)));
            }
            rows.add(cells);
        }
        return rows;
    }

    /** The value the file holds. A formula is not evaluated: its cached result is read as it is. */
    private static String valueOf(Cell cell, DataFormatter dates) {
        if (cell.getCellType() == CellType.FORMULA && cell instanceof XSSFCell xssf && !xssf.getCTCell().isSetV()) {
            return ""; // a formula that the file holds no result for: nothing is computed
        }
        CellType type = cell.getCellType() == CellType.FORMULA ? cell.getCachedFormulaResultType() : cell.getCellType();
        return switch (type) {
            case STRING -> cell.getStringCellValue();
            case NUMERIC -> DateUtil.isCellDateFormatted(cell) ? dates.formatCellValue(cell) : number(cell.getNumericCellValue());
            case BOOLEAN -> Boolean.toString(cell.getBooleanCellValue());
            default -> "";
        };
    }

    private static String number(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return "";
        }
        BigDecimal exact = new BigDecimal(Double.toString(value));
        return exact.signum() == 0 ? "0" : exact.stripTrailingZeros().toPlainString();
    }

    // ------------------------------------------------------------------------------------------------- common

    /** No control characters; a limit on the length. A cell is text for people, never something to run. */
    private static String clean(String text) {
        StringBuilder cleaned = new StringBuilder(Math.min(text.length(), MAX_CELL_LENGTH));
        for (int i = 0; i < text.length() && cleaned.length() < MAX_CELL_LENGTH; i++) {
            char c = text.charAt(i);
            cleaned.append(Character.isISOControl(c) ? ' ' : c);
        }
        return cleaned.toString().strip();
    }

    private static boolean startsWith(byte[] content, byte[] prefix) {
        if (content.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (content[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    /** No NUL byte in the first part: a binary file is not a CSV, whatever it is called. */
    private static boolean isText(byte[] content) {
        for (int i = 0; i < Math.min(content.length, 8192); i++) {
            if (content[i] == 0) {
                return false;
            }
        }
        return true;
    }
}
