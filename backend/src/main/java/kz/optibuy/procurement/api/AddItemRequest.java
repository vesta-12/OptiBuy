package kz.optibuy.procurement.api;

import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import kz.optibuy.procurement.persistence.CartItem.Kind;
import kz.optibuy.procurement.persistence.CartItem.RequiredAttribute;
import kz.optibuy.procurement.service.CartInput.NewItem;
import kz.optibuy.procurement.service.CartView.AttributeView;
import kz.optibuy.shared.measure.Quantity;

/**
 * {@code {kind, productId?, name?, categoryId?, quantity, requiredBrands?, requiredAttributes?, allowAnalogs?,
 * allowOverbuy?, maxOverbuy?, note?, cartVersion}}. Substitutes and extra volume are off unless the request says so.
 */
public record AddItemRequest(
        @NotNull Kind kind,
        UUID productId,
        @Size(max = 300) String name,
        UUID categoryId,
        @NotNull Quantity quantity,
        List<String> requiredBrands,
        List<AttributeView> requiredAttributes,
        Boolean allowAnalogs,
        Boolean allowOverbuy,
        Quantity maxOverbuy,
        @Size(max = 1000) String note,
        @NotNull @PositiveOrZero Long cartVersion) {

    NewItem toService() {
        List<RequiredAttribute> attributes = requiredAttributes == null ? null : requiredAttributes.stream()
                .map(attribute -> attribute == null ? null : new RequiredAttribute(attribute.key(), attribute.value())).toList();
        return new NewItem(kind, productId, name, categoryId, quantity, requiredBrands, attributes,
                Boolean.TRUE.equals(allowAnalogs), Boolean.TRUE.equals(allowOverbuy), maxOverbuy, note);
    }
}
