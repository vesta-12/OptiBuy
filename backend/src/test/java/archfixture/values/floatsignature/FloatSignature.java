package archfixture.values.floatsignature;

import java.math.BigDecimal;

/** Deliberately wrong: a value that passes through a double on its way in. */
public record FloatSignature(BigDecimal amount) {

    public static FloatSignature of(double amount) {
        return new FloatSignature(BigDecimal.valueOf(amount));
    }
}
