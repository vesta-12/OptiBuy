package kz.optibuy.shared.money;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import kz.optibuy.shared.api.InvalidValueException;

/**
 * An amount of money: a {@link BigDecimal} and an ISO 4217 currency code. This is the only type
 * for prices, costs and totals; never use {@code double}/{@code float} or a bare number.
 * <ul>
 *   <li>The scale is always the default number of fraction digits of the currency (2 for KZT).
 *       A value with more significant digits is rejected, never silently rounded.</li>
 *   <li>At most {@link #MAX_INTEGER_DIGITS} integer digits, which is what {@code numeric(19,4)} holds.
 *       Every result is checked too, so an overflow is an error here and not in the database.</li>
 *   <li>Rounding happens only where the caller asks for it: {@link #ofRounded},
 *       {@link #multiply(BigDecimal, RoundingMode)}.</li>
 *   <li>Arithmetic and comparison are defined only between the same currency.</li>
 *   <li>On the wire the amount is a JSON string ({@code "1250.00"}), so no client turns it into a float,
 *       and the currency is KZT, the only one in the contract. Other currencies work in code, but
 *       cannot be read back from JSON, so they cannot be stored in a JSON snapshot either.</li>
 * </ul>
 * As an {@code @Embeddable} it maps to the columns {@code amount} (use {@code numeric(19,4)}) and
 * {@code currency} ({@code varchar(3)}); an entity with several money fields must rename the
 * columns with {@code @AttributeOverride}.
 */
@Embeddable
@JsonIgnoreProperties(ignoreUnknown = true)
public record Money(
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        @Column(name = "amount", nullable = false, precision = 19, scale = 4)
        BigDecimal amount,
        @Column(name = "currency", nullable = false, length = 3)
        String currency) implements Comparable<Money> {

    /** Currency of the pilot (Almaty). */
    public static final String KZT = "KZT";

    public static final int MAX_INTEGER_DIGITS = 15;

    /** A value to round can be finer than an amount, but not without end: rounding has to go through its digits. */
    private static final int MAX_SCALE_TO_ROUND = 100;

    public Money {
        if (amount == null) {
            throw new InvalidValueException("amount", "Money amount must not be null");
        }
        amount = exactAmount(amount, fractionDigits(currency), currency);
    }

    /** The contract's {@code Decimal} is a string, so a JSON number is not read as an amount. */
    @JsonCreator
    private static Money fromJson(@JsonProperty("amount") Object amount, @JsonProperty("currency") String currency) {
        if (!KZT.equals(currency)) {
            throw new InvalidValueException("currency", "The contract has only KZT, got " + currency);
        }
        return new Money(DecimalText.fromJson("amount", amount), currency);
    }

    public static Money of(BigDecimal amount, String currency) {
        return new Money(amount, currency);
    }

    public static Money of(String amount, String currency) {
        return new Money(DecimalText.parse("amount", amount), currency);
    }

    public static Money zero(String currency) {
        return new Money(BigDecimal.ZERO, currency);
    }

    /** Explicit rounding of an exact value, {@link RoundingMode#HALF_UP}. */
    public static Money ofRounded(BigDecimal amount, String currency) {
        return new Money(rounded(amount, fractionDigits(currency), RoundingMode.HALF_UP), currency);
    }

    public Money add(Money other) {
        requireSameCurrency(other);
        return new Money(amount.add(other.amount), currency);
    }

    public Money subtract(Money other) {
        requireSameCurrency(other);
        return new Money(amount.subtract(other.amount), currency);
    }

    public Money negate() {
        return new Money(amount.negate(), currency);
    }

    /** Multiplication by a whole quantity, always exact. */
    public Money multiply(long quantity) {
        return new Money(amount.multiply(BigDecimal.valueOf(quantity)), currency);
    }

    /** Multiplication by a fractional factor; the caller states how the result is rounded. */
    public Money multiply(BigDecimal factor, RoundingMode roundingMode) {
        return new Money(rounded(amount.multiply(factor), amount.scale(), roundingMode), currency);
    }

    @JsonIgnore
    public boolean isZero() {
        return amount.signum() == 0;
    }

    @JsonIgnore
    public boolean isPositive() {
        return amount.signum() > 0;
    }

    @JsonIgnore
    public boolean isNegative() {
        return amount.signum() < 0;
    }

    @Override
    public int compareTo(Money other) {
        requireSameCurrency(other);
        return amount.compareTo(other.amount);
    }

    @Override
    public String toString() {
        return amount.toPlainString() + " " + currency;
    }

    private static BigDecimal exactAmount(BigDecimal value, int fractionDigits, String currency) {
        if (value.signum() == 0) {
            return BigDecimal.ZERO.setScale(fractionDigits);
        }
        requireInRange(value);
        BigDecimal stripped = value.stripTrailingZeros();
        if (stripped.scale() > fractionDigits) {
            throw new InvalidValueException("amount", "Amount " + value + " has more than "
                    + fractionDigits + " fraction digits for " + currency + "; round it explicitly");
        }
        return stripped.setScale(fractionDigits);
    }

    private static BigDecimal rounded(BigDecimal value, int fractionDigits, RoundingMode roundingMode) {
        if (value.signum() == 0) {
            return BigDecimal.ZERO.setScale(fractionDigits);
        }
        requireInRange(value);
        BigDecimal stripped = value.stripTrailingZeros();
        if (stripped.scale() > MAX_SCALE_TO_ROUND) {
            throw new InvalidValueException("amount", "Too many fraction digits to round: " + stripped.scale());
        }
        return stripped.setScale(fractionDigits, roundingMode);
    }

    /** Before setScale, which would spell out all the digits of a value like 1E+1000000. */
    private static void requireInRange(BigDecimal value) {
        // long, because an int overflows on the scale of 1E+2147483647 and the check would let it through
        if ((long) value.precision() - value.scale() > MAX_INTEGER_DIGITS) {
            throw new InvalidValueException("amount", "An amount can have at most " + MAX_INTEGER_DIGITS + " integer digits");
        }
    }

    private void requireSameCurrency(Money other) {
        if (!currency.equals(other.currency)) {
            throw new IllegalArgumentException("Currency mismatch: " + currency + " and " + other.currency);
        }
    }

    private static int fractionDigits(String currency) {
        if (currency == null) {
            throw new InvalidValueException("currency", "Money currency must not be null");
        }
        Currency parsed;
        try {
            parsed = Currency.getInstance(currency);
        } catch (IllegalArgumentException e) {
            throw new InvalidValueException("currency", "'" + currency + "' is not a valid ISO 4217 currency code");
        }
        if (parsed.getDefaultFractionDigits() < 0) {
            throw new InvalidValueException("currency", "'" + currency + "' is not a currency that can hold an amount");
        }
        return parsed.getDefaultFractionDigits();
    }
}
