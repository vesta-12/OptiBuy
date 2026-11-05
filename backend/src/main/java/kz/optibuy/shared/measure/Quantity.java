package kz.optibuy.shared.measure;

import java.math.BigDecimal;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import kz.optibuy.shared.money.DecimalText;
import kz.optibuy.shared.money.InvalidValueException;

/**
 * An exact amount in a unit. Equal amounts in one unit are equal objects: {@code 20} and {@code 20.00}
 * are stored as {@code 20}. {@code 1 KG} and {@code 1000 G} are the same amount, but not equal objects:
 * use {@link #isSameAmountAs}.
 * <p>
 * Zero and negative values are allowed, because a difference of two quantities can be either. What a
 * need or an overbuy must be is decided where it is used, with {@link #isPositive} and the like.
 * <p>
 * Nothing is ever rounded: a value out of the limits is rejected. Both limits are ours, not the
 * contract's. With {@link #MAX_SCALE} at 6, {@link BigDecimal#toString} never switches to exponent
 * form, so the JSON string stays plain. Together they fit a {@code numeric(18,6)} column.
 * <p>
 * Unknown JSON fields are ignored on every shared type. HTTP does that anyway, and Hibernate's own mapper
 * does not, so a stored snapshot would stop loading after a rollback. See {@code tasks/B0-05.md}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Quantity(@JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal value, MeasureUnit unit) {

    public static final int MAX_INTEGER_DIGITS = 12;
    public static final int MAX_SCALE = 6;

    public Quantity {
        if (value == null) {
            throw new InvalidValueException("value", "A quantity must have a value");
        }
        if (unit == null) {
            throw new InvalidValueException("unit", "A quantity must have a unit");
        }
        value = normalized(value);
    }

    public static Quantity of(String value, MeasureUnit unit) {
        return new Quantity(DecimalText.parse("value", value), unit);
    }

    @JsonCreator
    private static Quantity fromJson(@JsonProperty("value") Object value, @JsonProperty("unit") MeasureUnit unit) {
        return new Quantity(DecimalText.fromJson("value", value), unit);
    }

    /** The same amount in another unit of the same base. */
    public Quantity to(MeasureUnit target) {
        return target == unit ? this : new Quantity(valueIn(target), target);
    }

    /** The result is in the unit of this quantity. */
    public Quantity add(Quantity other) {
        return new Quantity(value.add(other.valueIn(unit)), unit);
    }

    /** The result is in the unit of this quantity. */
    public Quantity subtract(Quantity other) {
        return new Quantity(value.subtract(other.valueIn(unit)), unit);
    }

    public Quantity multiply(long factor) {
        return new Quantity(value.multiply(BigDecimal.valueOf(factor)), unit);
    }

    /** Across units of the same base. */
    public int compareAmountTo(Quantity other) {
        return value.compareTo(other.valueIn(unit));
    }

    public boolean isSameAmountAs(Quantity other) {
        return compareAmountTo(other) == 0;
    }

    @JsonIgnore
    public boolean isPositive() {
        return value.signum() > 0;
    }

    @JsonIgnore
    public boolean isNegative() {
        return value.signum() < 0;
    }

    @JsonIgnore
    public boolean isZero() {
        return value.signum() == 0;
    }

    /** The exact value in another unit of the same base. Not limited: comparison must work for any two quantities. */
    BigDecimal valueIn(MeasureUnit target) {
        if (!unit.isConvertibleTo(target)) {
            throw new IllegalArgumentException("Cannot convert " + unit + " to " + target);
        }
        // the factors are powers of ten, so the division always ends
        return target == unit ? value : value.multiply(unit.toBase()).divide(target.toBase());
    }

    @Override
    public String toString() {
        return value.toPlainString() + " " + unit;
    }

    private static BigDecimal normalized(BigDecimal value) {
        if (value.signum() == 0) {
            return BigDecimal.ZERO;
        }
        // before setScale, which would spell out all the digits of a value like 1E+1000000
        // long, because an int overflows on the scale of 1E+2147483647 and the check would let it through
        if ((long) value.precision() - value.scale() > MAX_INTEGER_DIGITS) {
            throw new InvalidValueException("value", "A quantity can have at most " + MAX_INTEGER_DIGITS + " integer digits");
        }
        BigDecimal stripped = value.stripTrailingZeros();
        if (stripped.scale() > MAX_SCALE) {
            throw new InvalidValueException("value", "A quantity can have at most " + MAX_SCALE + " fraction digits");
        }
        return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
    }
}
