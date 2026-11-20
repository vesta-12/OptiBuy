package kz.optibuy.optimization;

import java.util.Objects;

import kz.optibuy.shared.money.Money;

/** How a supplier charges for delivery to the zone of the branch. */
public sealed interface DeliveryRule {

    record Fixed(Money cost) implements DeliveryRule {
        public Fixed {
            Objects.requireNonNull(cost, "cost");
        }
    }

    /** Explicitly confirmed free delivery. */
    record Free() implements DeliveryRule { }

    /** Free from the threshold of goods; {@code otherwise} null = the price below it is unknown. */
    record FreeFrom(Money threshold, Money otherwise) implements DeliveryRule {
        public FreeFrom {
            Objects.requireNonNull(threshold, "threshold");
        }
    }

    record ByAgreement() implements DeliveryRule { }

    record Unknown() implements DeliveryRule { }
}
