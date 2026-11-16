package kz.optibuy.optimization;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import kz.optibuy.shared.measure.PackSpec;
import kz.optibuy.shared.measure.Price;
import kz.optibuy.shared.measure.Quantity;
import kz.optibuy.shared.measure.Tri;
import kz.optibuy.shared.money.Money;

/**
 * Everything the solver knows. It is a snapshot assembled by {@code procurement}: the solver reads no
 * database and no clock ({@code today} is passed in), so the same input always gives the same result.
 *
 * @param today               the day of the calculation; lead times are counted from it
 * @param desiredDeliveryDate nullable; without it lead times are not checked
 */
public record SolverInput(
        LocalDate today,
        LocalDate desiredDeliveryDate,
        List<NeedItem> items,
        List<SupplierInput> suppliers,
        Constraints constraints) {

    public SolverInput {
        Objects.requireNonNull(today, "today");
        items = List.copyOf(items);
        suppliers = List.copyOf(suppliers);
        constraints = constraints == null ? Constraints.none() : constraints;
    }

    /**
     * A line of the need. A need is not a package: {@code need} is in units of the product.
     *
     * @param productId      null for a custom item, which is never matched and stays open
     * @param allowOverbuy   false by default in the product: more than needed is bought only on explicit consent
     * @param maxOverbuy     nullable limit of the extra volume, in any unit of the need
     * @param requiredBrands empty = any brand
     */
    public record NeedItem(
            UUID itemId,
            UUID productId,
            Quantity need,
            boolean allowOverbuy,
            Quantity maxOverbuy,
            List<String> requiredBrands) {

        public NeedItem {
            Objects.requireNonNull(itemId, "itemId");
            Objects.requireNonNull(need, "need");
            requiredBrands = requiredBrands == null ? List.of() : List.copyOf(requiredBrands);
        }

        public static NeedItem of(UUID itemId, UUID productId, Quantity need) {
            return new NeedItem(itemId, productId, need, false, null, List.of());
        }
    }

    /**
     * @param zoneCoverage {@code NO} excludes the supplier, {@code UNKNOWN} keeps it but the result is preliminary
     * @param leadTimeDays null = unknown
     */
    public record SupplierInput(
            UUID supplierId,
            Tri zoneCoverage,
            Integer leadTimeDays,
            DeliveryRule delivery,
            MinimumOrderRule minimumOrder,
            List<OfferInput> offers) {

        public SupplierInput {
            Objects.requireNonNull(supplierId, "supplierId");
            zoneCoverage = zoneCoverage == null ? Tri.UNKNOWN : zoneCoverage;
            delivery = delivery == null ? new DeliveryRule.Unknown() : delivery;
            minimumOrder = minimumOrder == null ? new MinimumOrderRule.Unknown() : minimumOrder;
            offers = List.copyOf(offers);
        }
    }

    /**
     * @param price        may be unknown ({@code amount == null}); never treated as zero
     * @param availability {@code CONFIRMED | UNKNOWN | ABSENT}; null = UNKNOWN
     */
    public record OfferInput(
            UUID offerId,
            UUID productId,
            String brand,
            PackSpec pack,
            Price price,
            String availability) {

        public static final String AVAIL_CONFIRMED = "CONFIRMED";
        public static final String AVAIL_UNKNOWN = "UNKNOWN";
        public static final String AVAIL_ABSENT = "ABSENT";

        public OfferInput {
            Objects.requireNonNull(offerId, "offerId");
            Objects.requireNonNull(productId, "productId");
            Objects.requireNonNull(pack, "pack");
            availability = availability == null ? AVAIL_UNKNOWN : availability;
            if (!availability.equals(AVAIL_CONFIRMED) && !availability.equals(AVAIL_UNKNOWN) && !availability.equals(AVAIL_ABSENT)) {
                throw new IllegalArgumentException("Unknown availability: " + availability);
            }
        }
    }

    /** How a supplier charges for delivery. */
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

    /**
     * @param supplierMode        {@code ANY | SELECTED_ONLY}; null = ANY
     * @param selectedSupplierIds used in {@code SELECTED_ONLY}
     * @param maxSuppliers        nullable limit of suppliers in one variant
     */
    public record Constraints(
            String supplierMode,
            Set<UUID> selectedSupplierIds,
            Set<UUID> excludedSupplierIds,
            Integer maxSuppliers) {

        public static final String MODE_ANY = "ANY";
        public static final String MODE_SELECTED_ONLY = "SELECTED_ONLY";

        public Constraints {
            supplierMode = supplierMode == null ? MODE_ANY : supplierMode;
            if (!supplierMode.equals(MODE_ANY) && !supplierMode.equals(MODE_SELECTED_ONLY)) {
                throw new IllegalArgumentException("Unknown supplier mode: " + supplierMode);
            }
            selectedSupplierIds = selectedSupplierIds == null ? Set.of() : Set.copyOf(selectedSupplierIds);
            excludedSupplierIds = excludedSupplierIds == null ? Set.of() : Set.copyOf(excludedSupplierIds);
            if (maxSuppliers != null && maxSuppliers < 1) {
                throw new IllegalArgumentException("maxSuppliers must be at least 1, got " + maxSuppliers);
            }
        }

        public static Constraints none() {
            return new Constraints(MODE_ANY, Set.of(), Set.of(), null);
        }
    }
}
