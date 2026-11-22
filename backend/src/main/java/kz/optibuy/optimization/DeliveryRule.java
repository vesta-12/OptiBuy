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

    /**
     * D-38: the café picks the order up itself: a known zero, by its own choice. {@code procurement} gives such a supplier the zone
     * coverage {@code YES} and no lead time, so that the zone and the date do not exclude it.
     */
    record Pickup() implements DeliveryRule { }

    record ByAgreement() implements DeliveryRule { }

    record Unknown() implements DeliveryRule { }
}
