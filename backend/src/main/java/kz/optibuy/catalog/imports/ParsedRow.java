package kz.optibuy.catalog.imports;

import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import kz.optibuy.catalog.persistence.Offer.Availability;
import kz.optibuy.catalog.persistence.Product.StoredAttribute;
import kz.optibuy.shared.measure.PackSpec;
import kz.optibuy.shared.measure.Price;

/**
 * What the system understood of a row: the fields of {@code ImportRow.parsed} and what is kept beside them to judge
 * the row again after an edit (stored as {@code price_import_row.parsed}).
 * <ul>
 * <li>{@code price == null}: the text of the price is not a number; {@code price.amount == null}: no price at all
 * (never zero);</li>
 * <li>{@code pack == null}: the pack text was not understood;</li>
 * <li>{@code sku}, {@code attributes}, {@code priceText}, {@code duplicateOf}, {@code preferCreate},
 * {@code notes}: not in the contract's {@code parsed}; {@code notes} are the problems of the text of the file that
 * the user clears by correcting the field they name.</li>
 * </ul>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ParsedRow(String title, String brand, UUID categoryId, PackSpec pack, Price price,
        Availability availability, String sku, List<StoredAttribute> attributes, String priceText,
        Integer duplicateOf, boolean preferCreate, List<RowIssue> notes) {

    public ParsedRow {
        availability = availability == null ? Availability.UNKNOWN : availability;
        attributes = attributes == null ? List.of() : List.copyOf(attributes);
        notes = notes == null ? List.of() : List.copyOf(notes);
    }

    public ParsedRow withTitle(String value) {
        return new ParsedRow(value, brand, categoryId, pack, price, availability, sku, attributes, priceText,
                duplicateOf, preferCreate, notes);
    }

    public ParsedRow withBrand(String value) {
        return new ParsedRow(title, value, categoryId, pack, price, availability, sku, attributes, priceText,
                duplicateOf, preferCreate, notes);
    }

    public ParsedRow withCategory(UUID value) {
        return new ParsedRow(title, brand, value, pack, price, availability, sku, attributes, priceText,
                duplicateOf, preferCreate, notes);
    }

    public ParsedRow withPack(PackSpec value) {
        return new ParsedRow(title, brand, categoryId, value, price, availability, sku, attributes, priceText,
                duplicateOf, preferCreate, notes);
    }

    public ParsedRow withPrice(Price value) {
        return new ParsedRow(title, brand, categoryId, pack, value, availability, sku, attributes, priceText,
                duplicateOf, preferCreate, notes);
    }

    public ParsedRow withAvailability(Availability value) {
        return new ParsedRow(title, brand, categoryId, pack, price, value, sku, attributes, priceText,
                duplicateOf, preferCreate, notes);
    }

    public ParsedRow withPreferCreate(boolean value) {
        return new ParsedRow(title, brand, categoryId, pack, price, availability, sku, attributes, priceText,
                duplicateOf, value, notes);
    }

    public ParsedRow withDuplicateOf(Integer value) {
        return new ParsedRow(title, brand, categoryId, pack, price, availability, sku, attributes, priceText,
                value, preferCreate, notes);
    }

    /** The notes of the text of the file that are not about this field (the field was corrected, its notes are over). */
    public ParsedRow withoutNotesAbout(String field) {
        return new ParsedRow(title, brand, categoryId, pack, price, availability, sku, attributes, priceText,
                duplicateOf, preferCreate, notes.stream().filter(note -> !field.equals(note.field())).toList());
    }
}
