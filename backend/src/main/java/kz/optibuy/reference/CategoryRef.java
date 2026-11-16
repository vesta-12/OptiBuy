package kz.optibuy.reference;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

import kz.optibuy.shared.measure.LocalizedText;

/**
 * A category as other modules see it: its name in both languages and the characteristics that matter in it
 * ({@code docs/api/02-reference.md}, {@code AttributeDef}).
 */
public record CategoryRef(UUID id, LocalizedText name, List<AttributeDef> attributeDefs) {

    public CategoryRef {
        attributeDefs = List.copyOf(attributeDefs);
    }

    public String name(Locale language) {
        return name.in(language);
    }

    /** The definition of a characteristic by its key, or {@code null}. */
    public AttributeDef attributeDef(String key) {
        return attributeDefs.stream().filter(def -> def.key().equals(key)).findFirst().orElse(null);
    }

    public enum AttributeType { TEXT, NUMBER, ENUM, BOOLEAN }

    /** A characteristic of a category. {@code options} is empty unless the type is {@code ENUM}. */
    public record AttributeDef(String key, LocalizedText name, AttributeType type, String unit,
            List<Option> options, boolean filterable, boolean matchRelevant) {

        public AttributeDef {
            options = List.copyOf(options);
        }

        /** The option with this value, or {@code null}. */
        public Option option(String value) {
            return options.stream().filter(option -> option.value().equals(value)).findFirst().orElse(null);
        }
    }

    public record Option(String value, LocalizedText label) {
    }
}
