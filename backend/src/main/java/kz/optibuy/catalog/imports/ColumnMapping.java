package kz.optibuy.catalog.imports;

import java.util.List;
import java.util.Map;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonValue;

import kz.optibuy.shared.api.InvalidValueException;

/**
 * Which column of the file holds what ({@code ColumnMapping} of {@code docs/api/06-supplier.md}); a column is an index
 * from 0. The same record is the request and what is stored with the import. A field that is not set is not written.
 * <p>
 * The pack comes from {@code packText} («6х1 л», «мешок 25 кг»), or, when that column is not mapped, from the columns
 * {@code packKind}, {@code innerCount}, {@code contentValue}, {@code contentUnit}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public record ColumnMapping(
        @NotNull @PositiveOrZero Integer title,
        @PositiveOrZero Integer sku,
        @PositiveOrZero Integer brand,
        @PositiveOrZero Integer category,
        @PositiveOrZero Integer packText,
        @PositiveOrZero Integer packKind,
        @PositiveOrZero Integer innerCount,
        @PositiveOrZero Integer contentValue,
        @PositiveOrZero Integer contentUnit,
        @NotNull @PositiveOrZero Integer price,
        PricePer pricePer,
        @PositiveOrZero Integer availability,
        @Valid List<AttributeColumn> attributes) {

    public ColumnMapping {
        attributes = attributes == null ? null : List.copyOf(attributes);
    }

    /** What the price is for: a column that says it for each row, or one value for the whole file. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PricePer(Integer column, String fixed) {

        public PricePer {
            if ((column == null) == (fixed == null)) {
                throw new InvalidValueException("pricePer", "Name either a column or a fixed value");
            }
            if (column != null && column < 0) {
                throw new InvalidValueException("pricePer", "A column is an index from 0");
            }
        }

        /** The contract: {@code ColumnRef | { fixed: 'PACK' | MeasureUnit }}. */
        @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
        static PricePer fromJson(Object raw) {
            if (raw instanceof Integer column) {
                return new PricePer(column, null);
            }
            if (raw instanceof Map<?, ?> map && map.size() == 1 && map.get("fixed") instanceof String fixed) {
                return new PricePer(null, fixed);
            }
            throw new InvalidValueException("pricePer", "A column index or {fixed: ...}");
        }

        @JsonValue
        Object toJson() {
            return column != null ? column : Map.of("fixed", fixed);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AttributeColumn(@NotNull String key, @NotNull @PositiveOrZero Integer column) {
    }
}
