package kz.optibuy.procurement.service;

import java.util.List;
import java.util.UUID;

import kz.optibuy.catalog.SaleUnit;
import kz.optibuy.optimization.PlannerResult.DeliveryCost;
import kz.optibuy.procurement.service.CartView.MinimumOrderView;
import kz.optibuy.procurement.service.CartView.SupplierRefView;
import kz.optibuy.shared.money.Money;

/** {@code CheckoutPreview} of {@code docs/api/04-procurement.md}, "Оформление" (D-33). */
public record CheckoutPreview(List<PlanView> plans, String fingerprint, List<UUID> blockedOfferIds) {

    /** {@code fromOfferId}: the line of the cart this offer replaced (only in {@code FEWER_DELIVERIES}). */
    public record PlanLineView(UUID offerId, UUID fromOfferId, String name, String brand, SaleUnit saleUnit, String quantity,
            Money unitPrice, Money lineTotal) {
    }

    public record PartView(SupplierRefView supplier, List<PlanLineView> lines, Money goodsTotal, DeliveryCost delivery,
            MinimumOrderView minimumOrder, Money total) {
    }

    public record PlanTotals(Money goodsKnown, Money deliveryKnown, Money total) {
    }

    public record PlanView(String kind, List<PartView> parts, int deliveriesCount, PlanTotals totals, Money differenceFromAsIs,
            int replacements) {
    }
}
