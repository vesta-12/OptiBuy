package kz.optibuy.reference.api;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import kz.optibuy.reference.persistence.AttributeDefinition;
import kz.optibuy.reference.persistence.Category;
import kz.optibuy.reference.persistence.DeliveryZone;
import kz.optibuy.shared.i18n.ApiLanguages;
import kz.optibuy.shared.i18n.ApiMessages;
import kz.optibuy.shared.measure.LocalizedText;
import kz.optibuy.shared.measure.MeasureUnit;
import kz.optibuy.shared.measure.PackKind;

/** The bodies of {@code docs/api/02-reference.md}, texts in the language of the request. */
final class ReferenceResponses {

    private ReferenceResponses() {
    }

    record CategoryResponse(UUID id, UUID parentId, String name, String slug, int sortOrder,
            List<AttributeDefResponse> attributeDefs) {

        static CategoryResponse of(Category category, Locale language) {
            return new CategoryResponse(category.getId(), category.getParentId(), category.name().in(language),
                    category.getSlug(), category.getSortOrder(),
                    category.getAttributeDefs().stream().map(def -> AttributeDefResponse.of(def, language)).toList());
        }

        static List<CategoryResponse> list(List<Category> categories, Locale language) {
            return categories.stream().map(category -> of(category, language))
                    .sorted(Comparator.comparingInt(CategoryResponse::sortOrder)
                            .thenComparing(CategoryResponse::name, String.CASE_INSENSITIVE_ORDER))
                    .toList();
        }
    }

    record AttributeDefResponse(String key, String name, AttributeDefinition.Type type, String unit,
            List<OptionResponse> options, boolean filterable, boolean matchRelevant) {

        static AttributeDefResponse of(AttributeDefinition def, Locale language) {
            List<OptionResponse> options = def.options() == null ? null : def.options().stream()
                    .map(option -> new OptionResponse(option.value(), option.label().in(language))).toList();
            return new AttributeDefResponse(def.key(), def.name().in(language), def.type(), def.unit(), options,
                    def.filterable(), def.matchRelevant());
        }
    }

    record OptionResponse(String value, String label) {
    }

    record UnitsResponse(List<UnitInfo> units, List<PackKindInfo> packKinds) {

        static UnitsResponse of(ApiMessages messages, Locale language) {
            return new UnitsResponse(
                    Arrays.stream(MeasureUnit.values()).map(unit -> UnitInfo.of(unit, messages, language)).toList(),
                    Arrays.stream(PackKind.values()).map(kind -> new PackKindInfo(kind,
                            lookup(messages, "REFERENCE.packKind." + kind.name(), language))).toList());
        }
    }

    record UnitInfo(MeasureUnit code, String label, String shortLabel, MeasureUnit.Dimension dimension, String toBase) {

        static UnitInfo of(MeasureUnit unit, ApiMessages messages, Locale language) {
            return new UnitInfo(unit, lookup(messages, "REFERENCE.unit." + unit.name(), language),
                    lookup(messages, "REFERENCE.unit." + unit.name() + ".short", language),
                    unit.dimension(), unit.toBase().toPlainString());
        }
    }

    record PackKindInfo(PackKind code, String label) {
    }

    record DeliveryZoneResponse(UUID id, String city, String name, String description, int sortOrder) {

        static DeliveryZoneResponse of(DeliveryZone zone, Locale language) {
            LocalizedText name = new LocalizedText(zone.getNameRu(), blankToNull(zone.getNameKk()));
            String ru = blankToNull(zone.getDescriptionRu());
            String kk = blankToNull(zone.getDescriptionKk());
            String description = ApiLanguages.KK.getLanguage().equals(language.getLanguage()) && kk != null ? kk : ru;
            return new DeliveryZoneResponse(zone.getId(), zone.getCity(), name.in(language), description,
                    zone.getSortOrder());
        }

        static List<DeliveryZoneResponse> list(List<DeliveryZone> zones, Locale language) {
            return zones.stream().map(zone -> of(zone, language))
                    .sorted(Comparator.comparingInt(DeliveryZoneResponse::sortOrder)
                            .thenComparing(DeliveryZoneResponse::name, String.CASE_INSENSITIVE_ORDER))
                    .toList();
        }
    }

    /** The key is built from the enum constant; a test checks that every constant has a text in both bundles. */
    private static String lookup(ApiMessages messages, String key, Locale language) {
        return messages.text(key, null, language).text();
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text;
    }
}
