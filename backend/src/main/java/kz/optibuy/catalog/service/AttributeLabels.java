package kz.optibuy.catalog.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.springframework.stereotype.Component;

import kz.optibuy.catalog.persistence.Product.StoredAttribute;
import kz.optibuy.catalog.service.CatalogProducts.AttributeValue;
import kz.optibuy.reference.CategoryRef;
import kz.optibuy.reference.CategoryRef.AttributeDef;
import kz.optibuy.reference.CategoryRef.Option;
import kz.optibuy.shared.i18n.ApiMessages;

/**
 * The names and the display texts of stored characteristics, from what the category says about them: «3,2 %» for a
 * number with a unit, the label of an option, «да»/«нет» for a flag, a text as it is. A characteristic the category
 * does not know keeps its key as the name and its value as it is.
 */
@Component
class AttributeLabels {

    private final ApiMessages messages;

    AttributeLabels(ApiMessages messages) {
        this.messages = messages;
    }

    List<AttributeValue> of(List<StoredAttribute> stored, CategoryRef category, Locale language) {
        List<AttributeValue> values = new ArrayList<>();
        for (StoredAttribute attribute : stored) {
            AttributeDef def = category == null ? null : category.attributeDef(attribute.key());
            values.add(new AttributeValue(attribute.key(), def == null ? attribute.key() : def.name().in(language),
                    attribute.value(), display(def, attribute.value(), language)));
        }
        return values;
    }

    private String display(AttributeDef def, String value, Locale language) {
        if (def == null || value == null) {
            return value;
        }
        return switch (def.type()) {
            case NUMBER -> number(def, value);
            case ENUM -> {
                Option option = def.option(value);
                yield option == null ? value : option.label().in(language);
            }
            case BOOLEAN -> "true".equalsIgnoreCase(value) ? text("ATTRIBUTE.yes", language)
                    : "false".equalsIgnoreCase(value) ? text("ATTRIBUTE.no", language) : value;
            case TEXT -> value;
        };
    }

    private static String number(AttributeDef def, String value) {
        String shown;
        try {
            shown = new BigDecimal(value).stripTrailingZeros().toPlainString().replace('.', ',');
        } catch (NumberFormatException notANumber) {
            return value;
        }
        return def.unit() == null || def.unit().isBlank() ? shown : shown + " " + def.unit();
    }

    private String text(String key, Locale language) {
        return messages.text(key, new Object[0], language).text();
    }
}
