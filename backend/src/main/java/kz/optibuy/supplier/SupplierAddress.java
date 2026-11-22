package kz.optibuy.supplier;

import java.math.BigDecimal;
import java.util.Locale;

import kz.optibuy.shared.i18n.ApiLanguages;

/**
 * The address of the warehouse or office of a supplier (D-37), as the same type of a branch: the city is {@code ALMATY},
 * the street and the building are always there, the unit (an office), the comment and the point are optional. The point is
 * both coordinates or none: {@code null} means "not found on the map", never "0, 0".
 */
public record SupplierAddress(String city, String street, String building, String unit, String comment, BigDecimal lat,
        BigDecimal lng) {

    public static final String CITY_ALMATY = "ALMATY";

    public boolean located() {
        return lat != null && lng != null;
    }

    /**
     * The address in one line, in the language of the request: city, street as it was entered (no street-type word is added),
     * the building and the office. «Алматы, Абая, 10, офис 5» / «Алматы, Абай, 10, кеңсе 5». An office that already starts with
     * a word («оф. 5») is not prefixed again.
     */
    public String line(Locale language) {
        boolean kazakh = ApiLanguages.KK.getLanguage().equals(language == null ? null : language.getLanguage());
        StringBuilder line = new StringBuilder("Алматы, ").append(street).append(", ").append(building);
        if (unit != null && !unit.isBlank()) {
            line.append(", ");
            if (!Character.isLetter(unit.codePointAt(0))) {
                line.append(kazakh ? "кеңсе " : "офис ");
            }
            line.append(unit);
        }
        return line.toString();
    }
}
