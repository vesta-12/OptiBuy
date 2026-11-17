package kz.optibuy.procurement.persistence;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.type.SqlTypes;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import kz.optibuy.shared.measure.MeasureUnit;
import kz.optibuy.shared.measure.Quantity;

/**
 * One line of a need: a quantity that is needed (20 L, not "2 boxes"), not a pack. A {@code CATALOG} line points at a
 * product, a {@code CUSTOM} line is a name the user typed. Substitutes and extra volume are off by default and are
 * switched on only by an explicit choice; a limit of extra volume exists only together with that choice.
 */
@Entity
@Table(name = "cart_item")
public class CartItem {

    public enum Kind { CATALOG, CUSTOM }

    /** A required characteristic as stored: {@code {"key":"fat_percent","value":"3.2"}}. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RequiredAttribute(String key, String value) {
    }

    @Id
    @GeneratedValue
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "cart_id", nullable = false, updatable = false)
    private Cart cart;

    @Column(nullable = false)
    private int position;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private Kind kind;

    @Column(name = "product_id")
    private UUID productId;

    @Column(nullable = false, length = 300)
    private String name;

    @Column(name = "category_id")
    private UUID categoryId;

    @Column(name = "quantity_value", nullable = false, precision = 18, scale = 6)
    private BigDecimal quantityValue;

    @Enumerated(EnumType.STRING)
    @Column(name = "quantity_unit", nullable = false, length = 32)
    private MeasureUnit quantityUnit;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "required_brands", nullable = false, columnDefinition = "varchar(200)[]")
    private List<String> requiredBrands;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "required_attributes", nullable = false)
    private List<RequiredAttribute> requiredAttributes;

    @Column(name = "allow_analogs", nullable = false)
    private boolean allowAnalogs;

    @Column(name = "allow_overbuy", nullable = false)
    private boolean allowOverbuy;

    @Column(name = "max_overbuy_value", precision = 18, scale = 6)
    private BigDecimal maxOverbuyValue;

    @Enumerated(EnumType.STRING)
    @Column(name = "max_overbuy_unit", length = 32)
    private MeasureUnit maxOverbuyUnit;

    @Column(length = 1000)
    private String note;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    protected CartItem() {
    }

    /** A new line with the extra volume off and no substitutes: those are chosen later, on purpose. */
    public CartItem(Cart cart, int position, Kind kind, UUID productId, String name, UUID categoryId,
            Quantity quantity, Instant now) {
        this.cart = cart;
        this.position = position;
        this.kind = kind;
        this.productId = productId;
        this.name = name;
        this.categoryId = categoryId;
        this.requiredBrands = List.of();
        this.requiredAttributes = List.of();
        this.createdAt = now;
        this.updatedAt = now;
        changeQuantity(quantity);
    }

    public void changeQuantity(Quantity quantity) {
        this.quantityValue = quantity.value();
        this.quantityUnit = quantity.unit();
    }

    /** CUSTOM becomes CATALOG: the name and the category come from the product, the rest stays. */
    public void linkTo(UUID product, String productName, UUID productCategoryId) {
        this.kind = Kind.CATALOG;
        this.productId = product;
        this.name = productName;
        this.categoryId = productCategoryId;
    }

    public void rename(String newName) {
        this.name = newName;
    }

    public void recategorize(UUID newCategoryId) {
        this.categoryId = newCategoryId;
    }

    public void requireBrandsAndAttributes(List<String> brands, List<RequiredAttribute> attributes) {
        this.requiredBrands = List.copyOf(brands);
        this.requiredAttributes = List.copyOf(attributes);
    }

    public void allowAnalogs(boolean allowed) {
        this.allowAnalogs = allowed;
    }

    /** The consent to buy extra volume, with an optional limit; without the consent there is no limit. */
    public void allowOverbuy(boolean allowed, Quantity limit) {
        this.allowOverbuy = allowed;
        this.maxOverbuyValue = allowed && limit != null ? limit.value() : null;
        this.maxOverbuyUnit = allowed && limit != null ? limit.unit() : null;
    }

    public void annotate(String newNote) {
        this.note = newNote;
    }

    public void touch(Instant now) {
        this.updatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public int getPosition() {
        return position;
    }

    public Kind getKind() {
        return kind;
    }

    public UUID getProductId() {
        return productId;
    }

    public String getName() {
        return name;
    }

    public UUID getCategoryId() {
        return categoryId;
    }

    public Quantity quantity() {
        return new Quantity(quantityValue, quantityUnit);
    }

    public List<String> getRequiredBrands() {
        return requiredBrands == null ? List.of() : requiredBrands;
    }

    public List<RequiredAttribute> getRequiredAttributes() {
        return requiredAttributes == null ? List.of() : requiredAttributes;
    }

    public boolean isAllowAnalogs() {
        return allowAnalogs;
    }

    public boolean isAllowOverbuy() {
        return allowOverbuy;
    }

    /** The limit of extra volume, or {@code null}: no limit (when extra volume is allowed). */
    public Quantity maxOverbuy() {
        return maxOverbuyValue == null ? null : new Quantity(maxOverbuyValue, maxOverbuyUnit);
    }

    public String getNote() {
        return note;
    }

    public long getVersion() {
        return version;
    }
}
