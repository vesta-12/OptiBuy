package kz.optibuy.reference.persistence;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import kz.optibuy.shared.measure.LocalizedText;

/**
 * One characteristic of a category as it is stored in {@code category.attribute_defs} (a JSON array of these).
 * <p>
 * Stored shape, texts in both languages ({@code D-17}); {@code kk} may be absent, {@code ru} may not:
 * <pre>
 * { "key": "fat_percent",
 *   "name": { "ru": "Жирность", "kk": "Майлылығы" },
 *   "type": "NUMBER",                       // TEXT | NUMBER | ENUM | BOOLEAN
 *   "unit": "%",                            // or null
 *   "options": [ { "value": "cherry", "label": { "ru": "Черри", "kk": "Черри" } } ],   // ENUM only, else null
 *   "filterable": true,
 *   "matchRelevant": true }
 * </pre>
 * Read by Hibernate's own Jackson 2 mapper, hence {@code ignoreUnknown}: a field added later must not break
 * the reading of older rows (backend.md, "Снимки в JSONB").
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record AttributeDefinition(String key, LocalizedText name, Type type, String unit, List<Option> options,
        boolean filterable, boolean matchRelevant) {

    public enum Type { TEXT, NUMBER, ENUM, BOOLEAN }

    /** One allowed value of an {@code ENUM} characteristic. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Option(String value, LocalizedText label) {
    }
}
