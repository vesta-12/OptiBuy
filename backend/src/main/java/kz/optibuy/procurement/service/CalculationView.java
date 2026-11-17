package kz.optibuy.procurement.service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;

import kz.optibuy.optimization.SolverResult.DifferenceFrom;
import kz.optibuy.optimization.SolverResult.Outcome;
import kz.optibuy.optimization.SolverResult.ReasonCode;
import kz.optibuy.optimization.SolverResult.Strategy;
import kz.optibuy.optimization.SolverResult.Suggestion;
import kz.optibuy.optimization.SolverResult.Totals;
import kz.optibuy.optimization.SolverResult.UnknownPart;
import kz.optibuy.shared.measure.Quantity;
import kz.optibuy.shared.measure.Tri;
import kz.optibuy.shared.money.Money;

import tools.jackson.databind.JsonNode;

/**
 * A calculation as in the contract ({@code Calculation}, {@code docs/api/04-procurement.md}, "Расчёт"): the field names
 * are the contract's. It is written once as JSON (a snapshot) and read back as JSON; these records are the shape of
 * that JSON. An unknown amount is {@code null}, never zero.
 */
public record CalculationView(UUID id, UUID cartId, long cartVersion, Outcome outcome, List<VariantView> variants,
        List<ReasonView> reasons, List<UUID> openItemIds, Instant createdAt, boolean stale) {

    /** {@code isMySupplier} and {@code isPrivateRecord} are false until {@code relationships} exists (D-27). */
    public record SupplierRefView(UUID id, String name, String verificationStatus, boolean managed, boolean isMySupplier,
            boolean isPrivateRecord) {
    }

    /** {@code offerSnapshot}: the offer as the catalog showed it at the time of the calculation. */
    public record LineView(UUID itemId, UUID offerId, JsonNode offerSnapshot, JsonNode match, long packs,
            Quantity purchasedQuantity, Quantity neededQuantity, Quantity overbuy, Money overbuyCost, Money lineTotal) {
    }

    /** {@code KNOWN} with {@code cost}, {@code FREE}, or {@code UNKNOWN} with {@code reason}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DeliveryView(String kind, Money cost, String reason) {
    }

    /** {@code NONE}, {@code AMOUNT} with the amount and whether delivery counts, or {@code UNKNOWN}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MinimumRuleView(String kind, Money amount, Tri includesDelivery) {
    }

    public record MinimumOrderView(MinimumRuleView rule, Tri met, Money shortfall) {
    }

    public record PartView(SupplierRefView supplier, List<LineView> lines, Money goodsTotal, DeliveryView delivery,
            MinimumOrderView minimumOrder, Money total, List<UnknownPart> unknownParts) {
    }

    public record VariantView(UUID id, List<Strategy> strategies, boolean preliminary, int supplierCount,
            List<PartView> parts, Totals totals, List<UnknownPart> unknownParts, List<UUID> uncoveredItemIds,
            DifferenceFrom differenceFrom) {
    }

    public record ReasonView(ReasonCode code, List<UUID> itemIds, List<UUID> supplierIds, String message,
            Suggestion suggestion) {
    }
}
