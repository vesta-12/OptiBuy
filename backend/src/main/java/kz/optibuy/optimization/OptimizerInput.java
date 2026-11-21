package kz.optibuy.optimization;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import kz.optibuy.shared.measure.Quantity;
import kz.optibuy.shared.measure.Tri;
import kz.optibuy.shared.money.Money;

/**
 * What the optimizer knows (D-35): the lines of a cart with their need, every offer that could cover a line, what each supplier
 * said about delivery, the suppliers the café marked, and the conditions of the calculation. {@code procurement} assembles it;
 * the optimizer reads no database and no clock ({@code today} is given).
 *
 * @param candidates the offers that may cover a line: the line's own offer, other offers of the same product, and (flagged
 *        {@code alternative}) offers of similar products; the optimizer decides which of them are admissible
 * @param suppliers rules by supplier id; a supplier without an entry has said nothing (everything unknown)
 * @param mine "my suppliers" of the café; {@code blocked} the black list
 */
public record OptimizerInput(List<Line> lines, List<Candidate> candidates, Map<UUID, SupplierRules> suppliers, Set<UUID> mine,
        Set<UUID> blocked, Options options, LocalDate today) {

    public OptimizerInput {
        lines = List.copyOf(lines);
        candidates = List.copyOf(candidates);
        suppliers = Map.copyOf(suppliers);
        mine = Set.copyOf(mine);
        blocked = Set.copyOf(blocked);
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(today, "today");
    }

    /** The conditions the user set on the checkout screen. */
    public record Options(boolean allowAlternatives, boolean allowOverbuy, LocalDate desiredDeliveryDate) {

        public static final Options NONE = new Options(false, false, null);
    }

    /**
     * A line of the cart; its id is the id of its offer. {@code need} is in the base unit of the product, null when the content
     * of the offer is not known: such a line is only ever kept as it is. {@code quantity} is in sale units.
     */
    public record Line(UUID offerId, UUID productId, UUID supplierId, boolean locked, BigDecimal quantity, Quantity need) {
        public Line {
            Objects.requireNonNull(offerId, "offerId");
            Objects.requireNonNull(supplierId, "supplierId");
            Objects.requireNonNull(quantity, "quantity");
        }
    }

    /**
     * An offer that may cover the line {@code lineOfferId}. {@code contentPerUnit}: what one sale unit holds, in the base unit
     * (a pack: its total; weight: one kg or litre), null when unknown. {@code step} and {@code min} (in sale units) only for
     * {@code byWeight}. {@code unitPrice} null: the price is unknown, never zero.
     */
    public record Candidate(UUID lineOfferId, UUID offerId, UUID supplierId, UUID productId, boolean alternative,
            String saleUnitKey, boolean byWeight, BigDecimal step, BigDecimal min, Quantity contentPerUnit, Money unitPrice,
            String availability) {
        public Candidate {
            Objects.requireNonNull(lineOfferId, "lineOfferId");
            Objects.requireNonNull(offerId, "offerId");
            Objects.requireNonNull(supplierId, "supplierId");
        }
    }

    /** {@code leadTimeDays} null: the supplier has not said (allowed for any date). */
    public record SupplierRules(DeliveryRule delivery, MinimumOrderRule minimumOrder, Tri zoneCoverage, Integer leadTimeDays) {
        public SupplierRules {
            delivery = delivery == null ? new DeliveryRule.Unknown() : delivery;
            minimumOrder = minimumOrder == null ? new MinimumOrderRule.Unknown() : minimumOrder;
            zoneCoverage = zoneCoverage == null ? Tri.UNKNOWN : zoneCoverage;
        }

        public static SupplierRules unknown() {
            return new SupplierRules(null, null, null, null);
        }
    }
}
