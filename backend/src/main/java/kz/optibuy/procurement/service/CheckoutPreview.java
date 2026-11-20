package kz.optibuy.procurement.service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import kz.optibuy.catalog.SaleUnit;
import kz.optibuy.optimization.OptimizerInput;
import kz.optibuy.optimization.OptimizerResult.DeliveryCost;
import kz.optibuy.procurement.service.CartView.MinimumOrderView;
import kz.optibuy.procurement.service.CartView.SupplierRefView;
import kz.optibuy.shared.measure.Quantity;
import kz.optibuy.shared.money.Money;

/** {@code CheckoutPreview} of {@code docs/api/04-procurement.md}, "Оформление" (D-35). */
public record CheckoutPreview(OptionsView options, List<PlanView> plans, String recommended, String fingerprint, Instant calculatedAt,
        Instant cartUpdatedAt, List<UUID> blockedOfferIds) {

    /** {@code CheckoutOptions}. */
    public record OptionsView(boolean allowAlternatives, boolean allowOverbuy, java.time.LocalDate desiredDeliveryDate) {

        static OptionsView of(OptimizerInput.Options options) {
            return new OptionsView(options.allowAlternatives(), options.allowOverbuy(), options.desiredDeliveryDate());
        }
    }

    /** {@code cartOfferId}: the cart line this one covers; {@code change}: null, {@code SUPPLIER}, {@code PACK}, {@code ALTERNATIVE}. */
    public record PlanLineView(UUID offerId, UUID cartOfferId, UUID productId, String name, String brand, SaleUnit saleUnit,
            String quantity, Quantity need, Quantity purchased, Quantity overbuy, Money unitPrice, Money lineTotal, String change) {
    }

    public record PartView(SupplierRefView supplier, boolean mine, List<PlanLineView> lines, Money goodsTotal, DeliveryCost delivery,
            MinimumOrderView minimumOrder, Money total, List<String> why) {
    }

    public record PlanTotals(Money goodsKnown, Money deliveryKnown, Money total, int overbuyLines) {
    }

    public record ClarificationView(String kind, SupplierRefView supplier, UUID offerId) {
    }

    public record ExcludedView(SupplierRefView supplier, String reason) {
    }

    public record UnmetView(UUID cartOfferId, String name, List<String> reasons) {
    }

    public record PlanView(String kind, boolean feasible, List<PartView> parts, int deliveriesCount, PlanTotals totals,
            boolean confirmed, Money differenceFromAsIs, int replacements, List<ClarificationView> clarifications,
            List<ExcludedView> excluded, List<UnmetView> unmet) {
    }
}
