package kz.optibuy.procurement.service;

import java.math.BigDecimal;

import kz.optibuy.catalog.SaleUnit;
import kz.optibuy.shared.api.FieldValidationException;

/**
 * The quantity of a cart line by the sale unit of its offer (D-33): {@code PACK} is a whole number 1..9999; {@code WEIGHT}
 * is a multiple of the step, not below the minimum, with at most three decimals, up to 9999. The server decides; the client
 * only helps.
 */
final class QuantityRules {

    static final BigDecimal MAX = new BigDecimal("9999");

    private QuantityRules() {
    }

    /** @throws FieldValidationException on {@code quantity} when the value does not fit the unit */
    static BigDecimal check(SaleUnit unit, BigDecimal quantity) {
        BigDecimal value = quantity.stripTrailingZeros();
        if (value.signum() <= 0 || value.compareTo(MAX) > 0 || value.scale() > 3) {
            throw invalid();
        }
        if (unit.kind() == SaleUnit.Kind.PACK) {
            if (value.scale() > 0) {
                throw invalid();
            }
            return value.scale() < 0 ? value.setScale(0) : value;
        }
        if (value.compareTo(unit.min()) < 0 || value.remainder(unit.step()).signum() != 0) {
            throw invalid();
        }
        return value.scale() < 0 ? value.setScale(0) : value;
    }

    /** The plain text of a quantity: never an exponent. */
    static String text(BigDecimal quantity) {
        BigDecimal value = quantity.stripTrailingZeros();
        return (value.scale() < 0 ? value.setScale(0) : value).toPlainString();
    }

    /** Whether a stored quantity still fits the sale unit (the supplier may have changed the step since). */
    static boolean fits(SaleUnit unit, BigDecimal quantity) {
        try {
            check(unit, quantity);
            return true;
        } catch (FieldValidationException no) {
            return false;
        }
    }

    private static FieldValidationException invalid() {
        return new FieldValidationException("quantity", "VALIDATION.invalid");
    }
}
