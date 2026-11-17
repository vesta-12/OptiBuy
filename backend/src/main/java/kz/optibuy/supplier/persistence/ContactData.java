package kz.optibuy.supplier.persistence;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * One contact as it is stored in {@code supplier.contacts} (a JSON array of these). Read by Hibernate's own
 * Jackson 2 mapper, hence {@code ignoreUnknown}: a field added later must not break the reading of older rows.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ContactData(String kind, String value, String label, boolean preferred) {
}
