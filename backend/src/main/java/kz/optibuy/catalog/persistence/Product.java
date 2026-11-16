package kz.optibuy.catalog.persistence;

import java.util.List;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import kz.optibuy.shared.measure.MeasureUnit;

/**
 * A product of the common catalog: a normalized item without any promise of availability. Read-only here; products
 * are written by the supplier and operator tasks. The generated {@code search_text} is used by {@link ProductSearch}
 * only and is not mapped.
 */
@Entity
@Immutable
@Table(name = "product")
public class Product {

    @Id
    private UUID id;

    @Column(name = "category_id", nullable = false)
    private UUID categoryId;

    @Column(name = "name_ru", nullable = false, length = 300)
    private String nameRu;

    @Column(name = "name_kk", length = 300)
    private String nameKk;

    @Column(length = 200)
    private String brand;

    @Enumerated(EnumType.STRING)
    @Column(name = "base_unit", nullable = false, length = 32)
    private MeasureUnit baseUnit;

    @Column(name = "description_ru", length = 4000)
    private String descriptionRu;

    @Column(name = "description_kk", length = 4000)
    private String descriptionKk;

    @Column(name = "image_url", length = 2000)
    private String imageUrl;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private List<StoredAttribute> attributes;

    @Enumerated(EnumType.STRING)
    @Column(name = "review_status", nullable = false, length = 32)
    private ReviewStatus reviewStatus;

    @Column(name = "is_demo", nullable = false)
    private boolean demo;

    protected Product() {
    }

    /** A characteristic of a product as stored: {@code {"key":"fat_percent","value":"3.2"}}. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record StoredAttribute(String key, String value) {
    }

    /** {@code UNREVIEWED}: created by a supplier and not yet checked by an operator (U-05). */
    public enum ReviewStatus { VERIFIED, UNREVIEWED }

    public UUID getId() {
        return id;
    }

    public UUID getCategoryId() {
        return categoryId;
    }

    public String getNameRu() {
        return nameRu;
    }

    public String getNameKk() {
        return nameKk;
    }

    public String getBrand() {
        return brand;
    }

    public MeasureUnit getBaseUnit() {
        return baseUnit;
    }

    public String getDescriptionRu() {
        return descriptionRu;
    }

    public String getDescriptionKk() {
        return descriptionKk;
    }

    public String getImageUrl() {
        return imageUrl;
    }

    public List<StoredAttribute> getAttributes() {
        return attributes == null ? List.of() : attributes;
    }

    public ReviewStatus getReviewStatus() {
        return reviewStatus;
    }

    public boolean isDemo() {
        return demo;
    }
}
