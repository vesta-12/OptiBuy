package kz.optibuy.optimization;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import kz.optibuy.shared.measure.Tri;
import kz.optibuy.shared.money.Money;

/**
 * What the planner knows (D-33): the lines of a cart, what every supplier said about delivery, and the offers that could
 * replace a line. {@code procurement} assembles it; the planner reads no database and no clock.
 *
 * @param suppliers rules by supplier id; a supplier without an entry has said nothing (everything unknown)
 */
public record PlannerInput(List<Line> lines, Map<UUID, SupplierRules> suppliers, List<Candidate> candidates) {

    public PlannerInput {
        lines = List.copyOf(lines);
        suppliers = Map.copyOf(suppliers);
        candidates = List.copyOf(candidates);
    }

    /**
     * A line of the cart. {@code productId} is null for an offer that is not bound to a product: it is never moved.
     * {@code unitPrice} is null when the price is unknown: never taken for zero.
     */
    public record Line(UUID lineId, UUID offerId, UUID supplierId, UUID productId, String saleUnitKey, BigDecimal quantity,
            Money unitPrice) {
        public Line {
            Objects.requireNonNull(lineId, "lineId");
            Objects.requireNonNull(offerId, "offerId");
            Objects.requireNonNull(supplierId, "supplierId");
            Objects.requireNonNull(quantity, "quantity");
        }
    }

    /** An offer that may take the place of a line: the same product and the same sale unit are checked by the planner. */
    public record Candidate(UUID offerId, UUID supplierId, UUID productId, String saleUnitKey, Money unitPrice,
            String availability, Tri zoneCoverage) {
        public Candidate {
            Objects.requireNonNull(offerId, "offerId");
            Objects.requireNonNull(supplierId, "supplierId");
            zoneCoverage = zoneCoverage == null ? Tri.UNKNOWN : zoneCoverage;
        }
    }

    public record SupplierRules(DeliveryRule delivery, MinimumOrderRule minimumOrder, Tri zoneCoverage) {
        public SupplierRules {
            delivery = delivery == null ? new DeliveryRule.Unknown() : delivery;
            minimumOrder = minimumOrder == null ? new MinimumOrderRule.Unknown() : minimumOrder;
            zoneCoverage = zoneCoverage == null ? Tri.UNKNOWN : zoneCoverage;
        }

        public static SupplierRules unknown() {
            return new SupplierRules(null, null, null);
        }
    }
}
