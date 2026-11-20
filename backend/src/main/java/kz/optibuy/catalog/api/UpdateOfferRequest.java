package kz.optibuy.catalog.api;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import kz.optibuy.catalog.api.CreateOfferRequest.AttributeRequest;
import kz.optibuy.catalog.persistence.Offer.Availability;
import kz.optibuy.catalog.service.SupplierOffers.OfferChanges;
import kz.optibuy.shared.api.FieldValidationException;
import kz.optibuy.shared.measure.PackSpec;
import kz.optibuy.shared.measure.Price;
import tools.jackson.databind.JsonNode;

/**
 * A partial {@code OfferInput} and the {@code version} the client saw. A field that is not sent stays as it is. The
 * fields that can be cleared ({@code sku}, {@code brand}, {@code categoryId}, {@code productId},
 * {@code priceValidUntil}) are kept as a {@link JsonNode}: a missing field is {@code null}, a sent {@code null} is a
 * {@code NullNode} and clears the value. The others cannot be cleared: a title, a pack, a price (its amount may be
 * null: "цена по запросу") and an availability always have a value.
 */
public record UpdateOfferRequest(
        String title,
        JsonNode sku,
        JsonNode brand,
        JsonNode categoryId,
        JsonNode productId,
        @Valid List<AttributeRequest> attributes,
        PackSpec pack,
        Price price,
        JsonNode priceValidUntil,
        Availability availability,
        Boolean soldByWeight,
        JsonNode weightStep,
        JsonNode weightMin,
        @NotNull @PositiveOrZero Long version) {

    OfferChanges toService() {
        return new OfferChanges(title, optionalText("sku", sku), optionalText("brand", brand), id("categoryId", categoryId),
                id("productId", productId), CreateOfferRequest.attributes(attributes), pack, price,
                date("priceValidUntil", priceValidUntil), availability, soldByWeight,
                decimal("weightStep", weightStep), decimal("weightMin", weightMin));
    }

    private static Optional<String> optionalText(String field, JsonNode node) {
        if (node == null) {
            return null;
        }
        if (node.isNull()) {
            return Optional.empty();
        }
        if (!node.isString()) {
            throw new FieldValidationException(field, "VALIDATION.invalid");
        }
        return Optional.of(node.asString());
    }

    private static Optional<java.math.BigDecimal> decimal(String field, JsonNode node) {
        if (node == null) {
            return null;
        }
        if (node.isNull()) {
            return Optional.empty();
        }
        return Optional.of(kz.optibuy.catalog.service.SupplierOffers.decimal(field, optionalText(field, node).orElseThrow()));
    }

    private static Optional<UUID> id(String field, JsonNode node) {
        if (node == null) {
            return null;
        }
        if (node.isNull()) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(optionalText(field, node).orElseThrow()));
        } catch (IllegalArgumentException notAnId) {
            throw new FieldValidationException(field, "VALIDATION.invalid");
        }
    }

    private static Optional<LocalDate> date(String field, JsonNode node) {
        if (node == null) {
            return null;
        }
        if (node.isNull()) {
            return Optional.empty();
        }
        try {
            return Optional.of(LocalDate.parse(optionalText(field, node).orElseThrow()));
        } catch (DateTimeParseException notADate) {
            throw new FieldValidationException(field, "VALIDATION.invalid");
        }
    }
}
