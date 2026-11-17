package kz.optibuy.catalog.imports;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * A problem of a row ({@code issues[]} of {@code ImportRow}). {@code argument} is the value the message names (the text
 * of the price, the number of the duplicated row); the message itself is made when the row is shown, in the language of
 * the request.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RowIssue(Code code, String field, String argument) {

    /** {@code RowIssueCode} of the contract. */
    public enum Code {
        PRICE_MISSING, PRICE_NOT_NUMBER, PRICE_BASIS_AMBIGUOUS, PACK_UNPARSED, UNIT_UNKNOWN, CATEGORY_UNKNOWN,
        DUPLICATE_ROW, MATCH_UNCERTAIN, VALUE_SUSPICIOUS;

        /** By code only: on its own Jackson reads {@code 0} and {@code "0"} as the first constant. */
        @JsonCreator
        private static Code fromJson(String code) {
            return valueOf(code);
        }
    }

    /** How much the issue weighs on the row: an error keeps it from publication, a warning needs an acknowledgement. */
    public enum Severity { ERROR, WARNING }

    public static RowIssue of(Code code, String field, String argument) {
        return new RowIssue(code, field, argument);
    }
}
