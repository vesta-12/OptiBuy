package kz.optibuy.procurement.api;

import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import kz.optibuy.procurement.persistence.CartItem.Kind;
import kz.optibuy.procurement.persistence.CartItem.RequiredAttribute;
import kz.optibuy.procurement.service.CartInput.ItemChanges;
import kz.optibuy.procurement.service.CartView.AttributeView;
import kz.optibuy.shared.measure.Quantity;
import tools.jackson.databind.JsonNode;

/**
 * A partial {@code CartItem} and the {@code cartVersion} the client saw. A field that is not sent stays as it is;
 * {@code null} clears the category of a free item, the limit of extra volume or the note. A free item is linked to the
 * catalog with {@code {kind: 'CATALOG', productId}}; the way back is not possible.
 */
public record UpdateItemRequest(
        Kind kind,
        UUID productId,
        @Size(max = 300) String name,
        JsonNode categoryId,
        Quantity quantity,
        List<String> requiredBrands,
        List<AttributeView> requiredAttributes,
        Boolean allowAnalogs,
        Boolean allowOverbuy,
        JsonNode maxOverbuy,
        JsonNode note,
        @NotNull @PositiveOrZero Long cartVersion) {

    ItemChanges toService() {
        List<RequiredAttribute> attributes = requiredAttributes == null ? null : requiredAttributes.stream()
                .map(attribute -> attribute == null ? null : new RequiredAttribute(attribute.key(), attribute.value())).toList();
        return new ItemChanges(kind, productId, name, JsonFields.id("categoryId", categoryId), quantity, requiredBrands,
                attributes, allowAnalogs, allowOverbuy, JsonFields.quantity("maxOverbuy", maxOverbuy),
                JsonFields.nullableText("note", note, 1000));
    }
}
