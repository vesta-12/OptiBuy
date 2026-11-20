package kz.optibuy.catalog;

import java.math.BigDecimal;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;

import kz.optibuy.shared.measure.MeasureUnit;

/**
 * How an offer is sold to a café (D-33, {@code SaleUnit} of {@code docs/api/04-procurement.md}): whole {@code PACK}s, or
 * {@code WEIGHT} in kg or litres with a step and a minimum, only when the supplier marked the offer "by weight".
 * The fields of the other kind are absent from the JSON.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SaleUnit(Kind kind, MeasureUnit unit, @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal step,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal min, String label) {

    public enum Kind { PACK, WEIGHT }

    public static SaleUnit pack(String label) {
        return new SaleUnit(Kind.PACK, null, null, null, label);
    }

    public static SaleUnit weight(MeasureUnit unit, BigDecimal step, BigDecimal min, String label) {
        return new SaleUnit(Kind.WEIGHT, unit, plain(step), plain(min), label);
    }

    /** The same number without trailing zeros and never in exponent form: 0.500 is 0.5 and 10.0 is 10. */
    public static BigDecimal plain(BigDecimal value) {
        if (value == null) {
            return null;
        }
        BigDecimal stripped = value.stripTrailingZeros();
        return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
    }
}
