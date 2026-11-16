package kz.optibuy.reference.persistence;

import java.util.List;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * A row of {@code category}, read-only: the name and the characteristics. The dictionary is filled outside the API.
 * The characteristics are JSON with the shape {@code {key, name:{ru,kk}, type, unit, options:[{value,label:{ru,kk}}],
 * filterable, matchRelevant}}.
 */
@Entity
@Immutable
@Table(name = "category")
public class CategoryRecord {

    @Id
    private UUID id;

    @Column(name = "name_ru", nullable = false, length = 200)
    private String nameRu;

    @Column(name = "name_kk", length = 200)
    private String nameKk;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "attribute_defs", nullable = false)
    private List<AttributeDefData> attributeDefs;

    protected CategoryRecord() {
    }

    public UUID getId() {
        return id;
    }

    public String getNameRu() {
        return nameRu;
    }

    public String getNameKk() {
        return nameKk;
    }

    public List<AttributeDefData> getAttributeDefs() {
        return attributeDefs == null ? List.of() : attributeDefs;
    }

    /** One characteristic as stored. Unknown fields are ignored, so a later field does not break the reading. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AttributeDefData(String key, Text name, String type, String unit, List<OptionData> options,
            boolean filterable, boolean matchRelevant) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record OptionData(String value, Text label) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Text(String ru, String kk) {
    }
}
