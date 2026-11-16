package kz.optibuy.supplier.api;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import kz.optibuy.shared.api.FieldValidationException;
import kz.optibuy.shared.measure.LocalizedText;
import kz.optibuy.supplier.SupplierContact;
import kz.optibuy.supplier.service.SupplierProfileService.ProfileChanges;
import tools.jackson.databind.JsonNode;

/**
 * A partial {@code SupplierProfile} and the {@code version} the client saw. A field that is not sent stays as it
 * is. The description is kept as a {@link JsonNode}: a missing field is {@code null}, a sent {@code null} is a
 * {@code NullNode} and clears the text. {@code categoryIds} and {@code contacts} are sent whole and replace the
 * old ones; an empty list clears them.
 * <p>
 * {@code logoFileId} is accepted by the contract, but files are not in the MVP week: any value other than
 * {@code null} is answered {@code 400 VALIDATION_FAILED}. Temporary, until the files module exists.
 */
public record UpdateSupplierProfileRequest(
        JsonNode description,
        List<UUID> categoryIds,
        List<SupplierContact> contacts,
        JsonNode logoFileId,
        @NotNull @PositiveOrZero Long version) {

    ProfileChanges toService() {
        boolean logoGiven = logoFileId != null && !logoFileId.isNull();
        return new ProfileChanges(parseDescription(), categoryIds, contacts, logoGiven);
    }

    private Optional<LocalizedText> parseDescription() {
        if (description == null) {
            return null;
        }
        if (description.isNull()) {
            return Optional.empty();
        }
        if (!description.isObject()) {
            throw new FieldValidationException("description", "VALIDATION.invalid");
        }
        String russian = readString("description.ru", description.get("ru"), true);
        String kazakh = readString("description.kk", description.get("kk"), false);
        return Optional.of(new LocalizedText(russian, kazakh));
    }

    private static String readString(String field, JsonNode node, boolean required) {
        if (node == null || node.isNull()) {
            if (required) {
                throw new FieldValidationException(field, "VALIDATION.required");
            }
            return null;
        }
        if (!node.isString()) {
            throw new FieldValidationException(field, "VALIDATION.invalid");
        }
        String value = node.asString().strip();
        if (value.isEmpty()) {
            if (required) {
                throw new FieldValidationException(field, "VALIDATION.required");
            }
            return null;
        }
        if (value.length() > 4000) {
            throw new FieldValidationException(field, "VALIDATION.tooLong");
        }
        return value;
    }
}
