package kz.optibuy.reference;

import java.util.Locale;
import java.util.UUID;

import kz.optibuy.shared.measure.LocalizedText;

/** A delivery zone as other modules see it: its id and its name in both languages. */
public record DeliveryZoneRef(UUID id, LocalizedText name) {

    /** The name in the language of the request; Russian when there is no translation. */
    public String name(Locale language) {
        return name.in(language);
    }
}
