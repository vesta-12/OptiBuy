package kz.optibuy.procurement.api;

import java.math.BigDecimal;

import jakarta.validation.constraints.NotNull;

import kz.optibuy.shared.api.FieldValidationException;
import kz.optibuy.shared.api.InvalidValueException;
import kz.optibuy.shared.money.DecimalText;

/** {@code {quantity, locked?}} (D-35: {@code locked} omitted keeps it): a decimal string, in sale units (D-33). {@code 0} removes the line. The server checks it by the sale unit. */
public record CartLineRequest(@NotNull String quantity, Boolean locked) {

    BigDecimal value() {
        try {
            return DecimalText.parse("quantity", quantity);
        } catch (InvalidValueException notADecimal) {
            throw new FieldValidationException("quantity", "VALIDATION.invalid");
        }
    }
}
