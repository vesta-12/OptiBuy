package kz.optibuy.shared.measure;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

import kz.optibuy.shared.money.Money;

/**
 * A price and what it is for. A price per litre and a price per box do not mix, so the basis is always
 * there. An unknown price has {@code amount == null}, and every calculation on it gives an empty
 * result, never zero.
 * <p>
 * Calculations check the units first, even for an unknown price: a price per kilogram on a package of
 * litres is an error in the data either way. Whatever can come out inexact takes a {@link RoundingMode}
 * from the caller: {@link RoundingMode#UNNECESSARY} throws when the result is not exact. A small positive
 * amount can round to {@code 0.00}, so the caller who cannot accept that has to choose the mode.
 * <p>
 * Delivery, discounts and minimum orders are not here.
 */
public record Price(Money amount, PriceBasis per) {

    /** {@code Money} is documented to live in {@code numeric(19,4)}, which leaves this many. */
    private static final int MAX_INTEGER_DIGITS = 15;

    public Price {
        if (per == null) {
            throw new IllegalArgumentException("A price must say what it is for");
        }
        if (amount != null) {
            if (amount.isNegative()) {
                throw new IllegalArgumentException("A price cannot be negative: " + amount);
            }
            requireInRange(amount);
        }
    }

    public static Price known(Money amount, PriceBasis per) {
        if (amount == null) {
            throw new IllegalArgumentException("A known price must have an amount");
        }
        return new Price(amount, per);
    }

    public static Price unknown(PriceBasis per) {
        return new Price(null, per);
    }

    /** A missing {@code amount} is not the same as {@code null}: a misspelled field must not make a price unknown. */
    @JsonCreator
    private static Price fromJson(@JsonProperty(value = "amount", required = true) Money amount,
            @JsonProperty(value = "per", required = true) PriceBasis per) {
        return new Price(amount, per);
    }

    @JsonIgnore
    public boolean isKnown() {
        return amount != null;
    }

    /** The cost of whole packages. Rounding plays a part only for a price per unit. */
    public Optional<Money> forPacks(PackSpec pack, long packs, RoundingMode rounding) {
        Quantity total = pack.totalOf(packs);
        if (per == PriceBasis.PACK) {
            return Optional.ofNullable(amount).map(known -> inRange(known.multiply(packs)));
        }
        return forQuantity(total, rounding);
    }

    /** The cost of a quantity at a price per unit. A price per package has no such cost: see {@link #forPacks}. */
    public Optional<Money> forQuantity(Quantity quantity, RoundingMode rounding) {
        MeasureUnit unit = per.unit().orElseThrow(() ->
                new IllegalArgumentException("A price per package cannot be applied to a bare quantity"));
        if (quantity.isNegative()) {
            throw new IllegalArgumentException("Cannot price a negative quantity: " + quantity);
        }
        BigDecimal factor = quantity.valueIn(unit);
        return Optional.ofNullable(amount).map(known -> inRange(known.multiply(factor, rounding)));
    }

    /**
     * This price for one unit of {@code target}, which is {@code unitPrice} of an offer. {@code pack} is
     * the package the price belongs to; it decides how a price per package divides.
     */
    public Optional<Price> perUnit(MeasureUnit target, PackSpec pack, RoundingMode rounding) {
        Quantity total = pack.total();
        MeasureUnit unit = per.unit().orElse(total.unit());
        // both checks throw when the units do not convert
        total.valueIn(unit);
        BigDecimal unitsInTarget = new Quantity(BigDecimal.ONE, target).valueIn(unit);
        BigDecimal perTarget = per == PriceBasis.PACK ? total.valueIn(target) : null;
        return Optional.ofNullable(amount).map(known -> {
            Money result = perTarget != null
                    ? new Money(known.amount().divide(perTarget, known.amount().scale(), rounding), known.currency())
                    : known.multiply(unitsInTarget, rounding);
            return new Price(inRange(result), PriceBasis.of(target));
        });
    }

    private static Money inRange(Money money) {
        requireInRange(money);
        return money;
    }

    private static void requireInRange(Money money) {
        BigDecimal value = money.amount();
        if (value.signum() != 0 && (long) value.precision() - value.scale() > MAX_INTEGER_DIGITS) {
            throw new IllegalArgumentException("An amount can have at most " + MAX_INTEGER_DIGITS + " integer digits");
        }
    }
}
