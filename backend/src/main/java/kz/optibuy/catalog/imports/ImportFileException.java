package kz.optibuy.catalog.imports;

/**
 * A price list that cannot be read. The code is stored as {@code failure.code} of the import: {@code UNREADABLE_FILE},
 * {@code EMPTY_FILE}, {@code TOO_MANY_ROWS}, {@code TOO_MANY_COLUMNS}; {@code SHEET_NOT_FOUND} is for a chosen sheet
 * that the workbook does not have.
 */
public final class ImportFileException extends Exception {

    private static final long serialVersionUID = 1L;

    private final String code;

    public ImportFileException(String code, String message) {
        super(message, null, false, false);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
