package kz.optibuy.catalog.imports;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * The name of a sheet of a workbook, stored in the JSON array {@code price_import.sheets} as a plain string. A type of its
 * own (and not {@code List<String>}) so that Hibernate does not mix this column up with other lists of strings.
 */
public record SheetName(@JsonValue String value) {

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static SheetName of(String value) {
        return new SheetName(value);
    }
}
