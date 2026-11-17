package kz.optibuy.catalog.api;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import kz.optibuy.catalog.imports.ColumnMapping;
import kz.optibuy.catalog.persistence.Offer.Availability;
import kz.optibuy.catalog.service.PriceImports.ParsedChanges;
import kz.optibuy.catalog.service.PriceImports.RowChanges;
import kz.optibuy.shared.api.FieldValidationException;
import kz.optibuy.shared.measure.PackSpec;
import kz.optibuy.shared.measure.Price;
import tools.jackson.databind.JsonNode;

/** The bodies of the import routes of the operator ({@code docs/api/06-supplier.md}, "Импорт"). */
final class PriceImportRequests {

    private PriceImportRequests() {
    }

    /** {@code PUT …/mapping}: {@code sheet} and {@code headerRow} may be left out to keep what the import has. */
    record Mapping(String sheet, @PositiveOrZero Integer headerRow, @NotNull @Valid ColumnMapping mapping,
            @NotNull @PositiveOrZero Long version) {
    }

    /** {@code POST …/publish}. */
    record Publish(@NotNull @PositiveOrZero Long version) {
    }

    /** {@code POST …/rows/bulk}. */
    record Bulk(@NotNull List<UUID> rowIds, @NotNull String operation) {
    }

    /** The fields of {@code ImportRow.parsed} that can be changed; a field that is not sent stays as it is. */
    record Parsed(String title, JsonNode brand, JsonNode categoryId, PackSpec pack, Price price, Availability availability) {

        ParsedChanges toService() {
            return new ParsedChanges(title, optionalText("parsed.brand", brand), optionalId("parsed.categoryId", categoryId), pack,
                    price, availability);
        }
    }

    /**
     * {@code PATCH …/rows/{rowId}}. {@code productId} that is sent as {@code null} means "no product"; one that is not
     * sent is left as it is.
     */
    record Row(@Valid Parsed parsed, JsonNode productId, String action, Boolean acknowledged,
            @NotNull @PositiveOrZero Long version) {

        RowChanges toService() {
            return new RowChanges(parsed == null ? null : parsed.toService(), optionalId("productId", productId), action,
                    acknowledged);
        }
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

    private static Optional<UUID> optionalId(String field, JsonNode node) {
        Optional<String> text = optionalText(field, node);
        if (text == null) {
            return null;
        }
        try {
            return text.isEmpty() ? Optional.empty() : Optional.of(UUID.fromString(text.get()));
        } catch (IllegalArgumentException notAnId) {
            throw new FieldValidationException(field, "VALIDATION.invalid");
        }
    }
}
