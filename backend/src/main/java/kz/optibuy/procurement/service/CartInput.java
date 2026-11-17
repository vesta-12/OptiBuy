package kz.optibuy.procurement.service;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import kz.optibuy.procurement.persistence.Cart.SupplierMode;
import kz.optibuy.procurement.persistence.CartItem.Kind;
import kz.optibuy.procurement.persistence.CartItem.RequiredAttribute;
import kz.optibuy.shared.measure.Quantity;

/** What a client asks for, already parsed by the API: the input of {@link Carts}. */
public final class CartInput {

    private CartInput() {
    }

    public record NewCart(UUID branchId, String title) {
    }

    /** {@code null} means "not sent, leave as it is"; an empty {@code Optional} means "sent as null, clear it". */
    public record CartChanges(Optional<String> title, Optional<UUID> branchId) {
    }

    /** The limits of a need, whole: a missing list is an empty one. */
    public record Constraints(LocalDate desiredDeliveryDate, SupplierMode supplierMode, List<UUID> selectedSupplierIds,
            List<UUID> excludedSupplierIds, Integer maxSuppliers) {
    }

    /** {@code name} is for {@code CUSTOM}; a {@code CATALOG} item takes its name and category from the product. */
    public record NewItem(Kind kind, UUID productId, String name, UUID categoryId, Quantity quantity,
            List<String> requiredBrands, List<RequiredAttribute> requiredAttributes, boolean allowAnalogs,
            boolean allowOverbuy, Quantity maxOverbuy, String note) {
    }

    /**
     * A partial item. {@code null} is "not sent"; for the {@code Optional} fields an empty one means "sent as null,
     * clear it". {@code kind = CATALOG} with a {@code productId} links a {@code CUSTOM} item to the catalog.
     */
    public record ItemChanges(Kind kind, UUID productId, String name, Optional<UUID> categoryId, Quantity quantity,
            List<String> requiredBrands, List<RequiredAttribute> requiredAttributes, Boolean allowAnalogs,
            Boolean allowOverbuy, Optional<Quantity> maxOverbuy, Optional<String> note) {
    }
}
