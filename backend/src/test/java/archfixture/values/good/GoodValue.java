package archfixture.values.good;

import java.math.BigDecimal;

/** Deliberately right: what {@code ArchitectureRules} must accept for value types. */
public record GoodValue(BigDecimal amount) {
}
