package kz.optibuy.procurement.api;

import java.util.Optional;
import java.util.UUID;

import kz.optibuy.shared.api.FieldValidationException;
import kz.optibuy.shared.api.InvalidValueException;
import kz.optibuy.shared.measure.MeasureUnit;
import kz.optibuy.shared.measure.Quantity;
import tools.jackson.databind.JsonNode;

/**
 * Fields of a {@code PATCH} that can be cleared. They are kept as {@link JsonNode}: a missing field is {@code null}, a
 * sent {@code null} is a {@code NullNode} and means "clear" (Jackson would turn both into an empty {@code Optional}).
 * The result is the same: {@code null} for "not sent", an empty {@code Optional} for "clear".
 */
final class JsonFields {

    private JsonFields() {
    }

    static Optional<String> nullableText(String field, JsonNode node, int maxLength) {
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

    static Optional<UUID> id(String field, JsonNode node) {
        if (node == null) {
            return null;
        }
        if (node.isNull()) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(node.asString()));
        } catch (IllegalArgumentException | UnsupportedOperationException e) {
            throw new FieldValidationException(field, "VALIDATION.invalid");
        }
    }

    static Optional<Quantity> quantity(String field, JsonNode node) {
        if (node == null) {
            return null;
        }
        if (node.isNull()) {
            return Optional.empty();
        }
        if (!node.isObject() || !node.path("value").isString() || !node.path("unit").isString()) {
            throw new FieldValidationException(field, "VALIDATION.invalid");
        }
        MeasureUnit unit;
        try {
            unit = MeasureUnit.valueOf(node.path("unit").asString());
        } catch (IllegalArgumentException e) {
            throw new FieldValidationException(field + ".unit", "VALIDATION.invalid");
        }
        try {
            return Optional.of(Quantity.of(node.path("value").asString(), unit));
        } catch (InvalidValueException e) {
            throw new FieldValidationException(field + "." + e.field(), "VALIDATION.invalid");
        }
    }
}
