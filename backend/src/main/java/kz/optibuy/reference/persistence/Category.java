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

import kz.optibuy.shared.measure.LocalizedText;

/** A product category of the dictionary. Read-only here: the dictionary is filled outside the API. */
@Entity
@Immutable
@Table(name = "category")
public class Category {

    @Id
    private UUID id;

    @Column(name = "parent_id")
    private UUID parentId;

    @Column(nullable = false, length = 100)
    private String slug;

    @Column(name = "name_ru", nullable = false, length = 200)
    private String nameRu;

    @Column(name = "name_kk", length = 200)
    private String nameKk;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "attribute_defs", nullable = false)
    private List<AttributeDefinition> attributeDefs;

    @Column(nullable = false)
    private boolean archived;

    protected Category() {
    }

    public UUID getId() {
        return id;
    }

    public UUID getParentId() {
        return parentId;
    }

    public String getSlug() {
        return slug;
    }

    public LocalizedText name() {
        return new LocalizedText(nameRu, nameKk == null || nameKk.isBlank() ? null : nameKk);
    }

    public int getSortOrder() {
        return sortOrder;
    }

    public List<AttributeDefinition> getAttributeDefs() {
        return attributeDefs == null ? List.of() : attributeDefs;
    }

    public boolean isArchived() {
        return archived;
    }
}
