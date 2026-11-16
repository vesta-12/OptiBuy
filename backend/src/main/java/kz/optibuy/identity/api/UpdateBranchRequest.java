package kz.optibuy.identity.api;

import java.util.Optional;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import kz.optibuy.identity.service.BranchService;
import kz.optibuy.shared.api.FieldValidationException;
import tools.jackson.databind.JsonNode;

/**
 * A partial {@code Branch} and the {@code version} the client saw. A field that is not sent stays as it is.
 * The nullable fields are kept as {@link JsonNode}: a missing field is {@code null}, a sent {@code null} is a
 * {@code NullNode} and clears the value (Jackson would turn both into an empty {@code Optional}). The address
 * is sent whole and replaces the old one.
 */
public record UpdateBranchRequest(
        @Size(max = 200) String name,
        @Valid AddressDto address,
        JsonNode deliveryZoneId,
        JsonNode contactName,
        JsonNode contactPhone,
        JsonNode deliveryNotes,
        Boolean isDefault,
        @NotNull @PositiveOrZero Long version) {

    BranchService.BranchChanges toService() {
        return new BranchService.BranchChanges(name, address == null ? null : address.toService(),
                zone(deliveryZoneId), nullableString("contactName", contactName, 200), nullableString("contactPhone", contactPhone, 32),
                nullableString("deliveryNotes", deliveryNotes, 1000), isDefault);
    }

    private static Optional<UUID> zone(JsonNode node) {
        if (node == null) {
            return null;
        }
        if (node.isNull()) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(node.asString()));
        } catch (IllegalArgumentException | UnsupportedOperationException e) {
            throw new FieldValidationException("deliveryZoneId", "VALIDATION.invalid");
        }
    }

    private static Optional<String> nullableString(String field, JsonNode node, int maxLength) {
        if (node == null) {
            return null;
        }
        if (node.isNull()) {
            return Optional.empty();
        }
        if (!node.isString()) {
            throw new FieldValidationException(field, "VALIDATION.invalid");
        }
        if (node.asString().length() > maxLength) {
            throw new FieldValidationException(field, "VALIDATION.tooLong");
        }
        return Optional.of(node.asString());
    }
}
