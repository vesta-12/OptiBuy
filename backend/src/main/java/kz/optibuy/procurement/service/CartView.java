package kz.optibuy.procurement.service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;

import kz.optibuy.catalog.SaleUnit;
import kz.optibuy.optimization.OptimizerResult.DeliveryCost;
import kz.optibuy.shared.measure.Quantity;
import kz.optibuy.shared.measure.Tri;
import kz.optibuy.shared.money.Money;

/**
 * The cart of a branch as in the contract ({@code Cart}, {@code docs/api/04-procurement.md}, "Корзина", D-33): the field
 * names are the contract's. Prices, availability and delivery are the current ones: a cart is not a snapshot. An unknown
 * amount is {@code null}, never zero. Quantities are decimal strings.
 */
public record CartView(UUID id, BranchView branch, List<LineView> lines, List<GroupView> groups, TotalsView totals,
        Instant updatedAt) {

    public record BranchView(UUID id, String name, UUID deliveryZoneId) {
    }

    public record SupplierRefView(UUID id, String name, String verificationStatus, boolean managed, boolean isMySupplier,
            boolean isPrivateRecord) {
    }

    public record ProductView(UUID id, String name, String brand, String imageUrl) {
    }

    /** {@code problem}: {@code UNAVAILABLE} when the offer is gone, hidden or ABSENT; such a line cannot be ordered. */
    public record LineView(UUID offerId, ProductView product, SupplierRefView supplier, SaleUnit saleUnit, Money unitPrice,
            String quantity, Money lineTotal, String availability, String priceStatus, String problem, boolean locked,
            Quantity need, Instant addedAt) {
    }

    /** {@code NONE}, {@code AMOUNT} with the amount and whether delivery counts, or {@code UNKNOWN}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MinimumRuleView(String kind, Money amount, Tri includesDelivery) {
    }

    public record MinimumOrderView(MinimumRuleView rule, Tri met, Money shortfall) {
    }

    /** One future delivery. */
    public record GroupView(SupplierRefView supplier, List<LineView> lines, Money goodsTotal, DeliveryCost delivery,
            MinimumOrderView minimumOrder, Money total, boolean pickupAvailable, boolean pickup) {
    }

    public record TotalsView(Money goodsKnown, Money deliveryKnown, Money total, int linesCount, int deliveriesCount) {
    }
}
