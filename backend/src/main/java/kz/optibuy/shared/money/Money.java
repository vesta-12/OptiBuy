package kz.optibuy.shared.money;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Currency;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/**
 * An amount of money: a {@link BigDecimal} and an ISO 4217 currency code. This is the only type
 * for prices, costs and totals; never use {@code double}/{@code float} or a bare number.
 * <ul>
 *   <li>The scale is always the default number of fraction digits of the currency (2 for KZT).
 *       A value with more significant digits is rejected, never silently rounded.</li>
 *   <li>Rounding happens only where the caller asks for it: {@link #ofRounded},
 *       {@link #multiply(BigDecimal, RoundingMode)}.</li>
 *   <li>Arithmetic and comparison are defined only between the same currency.</li>
 *   <li>On the wire the amount is a JSON string ({@code "1250.00"}), so no client turns it into a float.</li>
 * </ul>
 * As an {@code @Embeddable} it maps to the columns {@code amount} (use {@code numeric(19,4)}) and
 * {@code currency} ({@code varchar(3)}); an entity with several money fields must rename the
 * columns with {@code @AttributeOverride}.
 */
@Embeddable
public record Money(
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        @Column(name = "amount", nullable = false, precision = 19, scale = 4)
        BigDecimal amount,
        @Column(name = "currency", nullable = false, length = 3)
        String currency) implements Comparable<Money> {

    /** Currency of the pilot (Almaty). */
    public static final String KZT = "KZT";

    public Money {
        if (amount == null) {
            throw new IllegalArgumentException("Money amount must not be null");
        }
        int fractionDigits = fractionDigits(currency);
        try {
            amount = amount.setScale(fractionDigits, RoundingMode.UNNECESSARY);
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("Amount " + amount.toPlainString() + " has more than "
                    + fractionDigits + " fraction digits for " + currency + "; round it explicitly", e);
        }
    }

    /** The contract's {@code Decimal} is a string, so a JSON number is not read as an amount. */
    @JsonCreator
    private static Money fromJson(@JsonProperty("amount") Object amount, @JsonProperty("currency") String currency) {
        return new Money(DecimalText.fromJson(amount), currency);
    }

    public static Money of(BigDecimal amount, String currency) {
        return new Money(amount, currency);
    }

    public static Money of(String amount, String currency) {
        return new Money(new BigDecimal(amount), currency);
    }

    public static Money zero(String currency) {
        return new Money(BigDecimal.ZERO, currency);
    }

    /** Explicit rounding of an exact value, {@link RoundingMode#HALF_UP}. */
    public static Money ofRounded(BigDecimal amount, String currency) {
        return new Money(amount.setScale(fractionDigits(currency), RoundingMode.HALF_UP), currency);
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
        return new Money(amount.multiply(factor).setScale(amount.scale(), roundingMode), currency);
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

    private void requireSameCurrency(Money other) {
        if (!currency.equals(other.currency)) {
            throw new IllegalArgumentException("Currency mismatch: " + currency + " and " + other.currency);
        }
    }

    private static int fractionDigits(String currency) {
        if (currency == null) {
            throw new IllegalArgumentException("Money currency must not be null");
        }
        Currency parsed;
        try {
            parsed = Currency.getInstance(currency);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("'" + currency + "' is not a valid ISO 4217 currency code", e);
        }
        if (parsed.getDefaultFractionDigits() < 0) {
            throw new IllegalArgumentException("'" + currency + "' is not a currency that can hold an amount");
        }
        return parsed.getDefaultFractionDigits();
    }
}
