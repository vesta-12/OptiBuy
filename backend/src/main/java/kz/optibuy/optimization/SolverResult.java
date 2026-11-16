package kz.optibuy.optimization;

import java.util.List;
import java.util.UUID;

import kz.optibuy.shared.measure.Quantity;
import kz.optibuy.shared.measure.Tri;
import kz.optibuy.shared.money.Money;

/**
 * The answer of the solver. It mirrors the calculation of {@code docs/api/04-procurement.md}, but holds ids
 * where the contract holds snapshots: {@code procurement} attaches supplier and offer snapshots.
 * <p>
 * An unknown amount is {@code null}, never zero. {@code variants} is empty for {@code NO_FEASIBLE_OPTION}
 * and is never padded up to three.
 */
public record SolverResult(
        Outcome outcome,
        List<VariantResult> variants,
        List<Reason> reasons,
        List<UUID> openItemIds) {

    public SolverResult {
        variants = List.copyOf(variants);
        reasons = List.copyOf(reasons);
        openItemIds = List.copyOf(openItemIds);
    }

    public enum Outcome { COMPLETE, PARTIAL, NO_FEASIBLE_OPTION }

    public enum Strategy { LOWEST_CONFIRMED_TOTAL, FEWEST_SUPPLIERS, SELECTED_SUPPLIERS_ONLY }

    public enum UnknownPart { PRICE, DELIVERY, AVAILABILITY, MINIMUM_ORDER }

    public enum ReasonCode {
        NO_OFFERS_FOR_ITEM, ZONE_NOT_COVERED, DELIVERY_DATE_UNREACHABLE, OVERBUY_NOT_ALLOWED,
        OVERBUY_LIMIT_EXCEEDED, BRAND_REQUIREMENT, MINIMUM_ORDER_NOT_MET, MAX_SUPPLIERS_EXCEEDED,
        SUPPLIER_EXCLUDED, OUT_OF_STOCK
    }

    /** Only a hint for a button that changes a constraint; the solver never relaxes one itself. */
    public enum Suggestion { ALLOW_OVERBUY, RAISE_MAX_SUPPLIERS, CHANGE_DATE, CHANGE_SUPPLIERS }

    public enum DeliveryKind { KNOWN, FREE, UNKNOWN }

    public enum UnknownDeliveryReason { NOT_SPECIFIED, BY_AGREEMENT, ZONE_UNKNOWN }

    /** {@code cost} is set only for {@code KNOWN}, {@code reason} only for {@code UNKNOWN}. */
    public record DeliveryCost(DeliveryKind kind, Money cost, UnknownDeliveryReason reason) { }

    /** {@code required} is null when there is no (or an unknown) minimum; {@code shortfall} only when {@code met == NO}. */
    public record MinimumOrderCheck(Tri met, Money required, Money shortfall) { }

    public record LineResult(
            UUID itemId,
            UUID offerId,
            long packs,
            Quantity purchasedQuantity,
            Quantity neededQuantity,
            Quantity overbuy,
            Money overbuyCost,
            Money lineTotal,
            boolean availabilityConfirmed) { }

    public record SupplierPartResult(
            UUID supplierId,
            List<LineResult> lines,
            Money goodsTotal,
            Money goodsKnown,
            DeliveryCost delivery,
            MinimumOrderCheck minimumOrder,
            Money total,
            List<UnknownPart> unknownParts) { }

    public record Totals(Money goodsKnown, Money deliveryKnown, Money total, Money overbuyCost) { }

    public record DifferenceFrom(UUID variantId, Money amount) { }

    public record VariantResult(
            UUID id,
            List<Strategy> strategies,
            boolean preliminary,
            int supplierCount,
            List<SupplierPartResult> parts,
            Totals totals,
            List<UnknownPart> unknownParts,
            List<UUID> uncoveredItemIds,
            DifferenceFrom differenceFrom) { }

    public record Reason(
            ReasonCode code,
            List<UUID> itemIds,
            List<UUID> supplierIds,
            String message,
            Suggestion suggestion) { }
}
