package kz.optibuy.procurement.api;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import kz.optibuy.procurement.service.CartInput.CartChanges;
import tools.jackson.databind.JsonNode;

/**
 * {@code {title?, branchId?, version}}. A field that is not sent stays as it is; {@code null} clears the title or the
 * branch (a branch is cleared only by a member who may see all branches, see {@code Carts}).
 */
public record UpdateCartRequest(JsonNode title, JsonNode branchId, @NotNull @PositiveOrZero Long version) {

    CartChanges toService() {
        return new CartChanges(JsonFields.nullableText("title", title, 200), JsonFields.id("branchId", branchId));
    }
}
