package kz.optibuy.optimization;

import java.util.Objects;

import kz.optibuy.shared.measure.Tri;
import kz.optibuy.shared.money.Money;

/** The minimum order of a supplier. {@code Unknown} is not "no minimum". */
public sealed interface MinimumOrderRule {

    record None() implements MinimumOrderRule { }

    /** @param includesDelivery whether the delivery counts towards the minimum */
    record Amount(Money minimum, Tri includesDelivery) implements MinimumOrderRule {
        public Amount {
            Objects.requireNonNull(minimum, "minimum");
            includesDelivery = includesDelivery == null ? Tri.UNKNOWN : includesDelivery;
        }
    }

    record Unknown() implements MinimumOrderRule { }
}
