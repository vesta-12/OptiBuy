package kz.optibuy.procurement.service;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import kz.optibuy.procurement.persistence.Cart;
import kz.optibuy.procurement.persistence.Cart.SupplierMode;
import kz.optibuy.procurement.persistence.CartItem.Kind;
import kz.optibuy.shared.measure.Quantity;

/**
 * A need as in the contract ({@code Cart}, {@code docs/api/04-procurement.md}). It is what the API sends, so the field
 * names are the contract's. {@code latestCalculation} is {@code null} and the {@code coverage} of every item is
 * {@code NOT_CALCULATED} until the need is calculated (M-08).
 */
public record CartView(UUID id, String title, BranchView branch, Cart.Status status, List<ItemView> items,
        ConstraintsView constraints, List<Missing> missingForCalculation, LatestCalculation latestCalculation,
        UUID repeatedFromPurchaseId, UUID purchaseId, UserView createdBy, Instant createdAt, Instant updatedAt,
        long version) {

    /** What is missing before a calculation can run. */
    public enum Missing { BRANCH, DELIVERY_ZONE, DELIVERY_DATE, ITEMS }

    /** What the newest calculation says (M-08); {@code stale}: the need changed after it. */
    public record LatestCalculation(UUID id, String outcome, Instant createdAt, boolean stale) {
    }

    /** {@code OPEN}: no suitable offer (after a calculation); {@code NOT_CALCULATED}: not calculated, or changed since. */
    public enum Coverage { COVERED, OPEN, NOT_CALCULATED }

    public record BranchView(UUID id, String name, UUID deliveryZoneId) {
    }

    public record UserView(UUID id, String displayName) {
    }

    public record ConstraintsView(LocalDate desiredDeliveryDate, SupplierMode supplierMode, List<UUID> selectedSupplierIds,
            List<UUID> excludedSupplierIds, Integer maxSuppliers) {
    }

    public record AttributeView(String key, String value) {
    }

    public record ItemView(UUID id, Kind kind, UUID productId, String name, UUID categoryId, Quantity quantity,
            List<String> requiredBrands, List<AttributeView> requiredAttributes, boolean allowAnalogs,
            boolean allowOverbuy, Quantity maxOverbuy, String note, Coverage coverage, long version) {
    }

    /** A row of the list ({@code CartSummary}). */
    public record Summary(UUID id, String title, BranchView branch, Cart.Status status, Instant updatedAt,
            UserView createdBy, long itemsCount, long openItemsCount, long version) {
    }
}
