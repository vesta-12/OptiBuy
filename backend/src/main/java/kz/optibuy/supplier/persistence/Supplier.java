package kz.optibuy.supplier.persistence;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import kz.optibuy.supplier.SupplierAddress;

/**
 * A supplier profile. The supplier edits only what the cabinet shows: description, categories, contacts and the address ({@code D-37}).
 * The requisites, the verification status and the publication are set outside the cabinet (the organization,
 * an operator), so there are no setters for them ({@code D-27}).
 */
@Entity
@Table(name = "supplier")
public class Supplier {

    @Id
    private UUID id;

    @Column(name = "organization_id")
    private UUID organizationId;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(name = "legal_name", length = 300)
    private String legalName;

    @Column(length = 12)
    private String bin;

    @Column(name = "description_ru", length = 4000)
    private String descriptionRu;

    @Column(name = "description_kk", length = 4000)
    private String descriptionKk;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private List<ContactData> contacts;

    @Column(name = "address_city", length = 16)
    private String addressCity;

    @Column(name = "address_street", length = 200)
    private String addressStreet;

    @Column(name = "address_building", length = 50)
    private String addressBuilding;

    @Column(name = "address_unit", length = 50)
    private String addressUnit;

    @Column(name = "address_comment", length = 500)
    private String addressComment;

    @Column(name = "address_lat", precision = 9, scale = 6)
    private BigDecimal addressLat;

    @Column(name = "address_lng", precision = 9, scale = 6)
    private BigDecimal addressLng;

    @Column(name = "verification_status", nullable = false, length = 32)
    private String verificationStatus;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "source_kind", nullable = false, length = 32)
    private String sourceKind;

    @Column(name = "source_label", length = 300)
    private String sourceLabel;

    @Column(name = "source_url", length = 2000)
    private String sourceUrl;

    @Column(name = "is_demo", nullable = false)
    private boolean demo;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    @ElementCollection
    @CollectionTable(name = "supplier_category", joinColumns = @JoinColumn(name = "supplier_id"))
    @Column(name = "category_id", nullable = false)
    @BatchSize(size = 50)
    private Set<UUID> categoryIds = new HashSet<>();

    protected Supplier() {
    }

    public UUID getId() {
        return id;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public String getName() {
        return name;
    }

    public String getLegalName() {
        return legalName;
    }

    public String getBin() {
        return bin;
    }

    public String getDescriptionRu() {
        return descriptionRu;
    }

    public String getDescriptionKk() {
        return descriptionKk;
    }

    public List<ContactData> getContacts() {
        return contacts == null ? List.of() : contacts;
    }

    public String getAddressCity() {
        return addressCity;
    }

    public String getAddressStreet() {
        return addressStreet;
    }

    public String getAddressBuilding() {
        return addressBuilding;
    }

    public String getAddressUnit() {
        return addressUnit;
    }

    public String getAddressComment() {
        return addressComment;
    }

    public BigDecimal getAddressLat() {
        return addressLat;
    }

    public BigDecimal getAddressLng() {
        return addressLng;
    }

    /** The address as the other layers see it, or {@code null} when the supplier gave none. */
    public SupplierAddress address() {
        return addressStreet == null ? null : new SupplierAddress(addressCity, addressStreet, addressBuilding, addressUnit,
                addressComment, addressLat, addressLng);
    }

    public String getVerificationStatus() {
        return verificationStatus;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }

    public boolean isPublished() {
        return publishedAt != null;
    }

    public String getSourceKind() {
        return sourceKind;
    }

    public String getSourceLabel() {
        return sourceLabel;
    }

    public String getSourceUrl() {
        return sourceUrl;
    }

    public boolean isDemo() {
        return demo;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public long getVersion() {
        return version;
    }

    public Set<UUID> getCategoryIds() {
        return Set.copyOf(categoryIds);
    }

    /** Sets the description; {@code null} clears it (Russian is required when there is a text). */
    public void describe(String russian, String kazakh) {
        this.descriptionRu = russian;
        this.descriptionKk = russian == null ? null : kazakh;
    }

    public void replaceCategories(Set<UUID> ids) {
        categoryIds.retainAll(ids);
        categoryIds.addAll(ids);
    }

    public void replaceContacts(List<ContactData> newContacts) {
        this.contacts = List.copyOf(newContacts);
    }

    /** The address as a whole ({@code null} clears it); the point is both coordinates or none. */
    public void relocate(String city, String street, String building, String unit, String comment, BigDecimal lat, BigDecimal lng) {
        this.addressCity = city;
        this.addressStreet = street;
        this.addressBuilding = building;
        this.addressUnit = unit;
        this.addressComment = comment;
        this.addressLat = lat;
        this.addressLng = lng;
    }

    /** D-42: the requisites, which only staff changes. */
    public void rename(String name, String legalName, String bin) {
        this.name = name;
        this.legalName = legalName;
        this.bin = bin;
    }

    /** D-42: verified by staff and shown to cafés. The first publication keeps its date. */
    public void publishVerified(Instant now) {
        this.verificationStatus = "VERIFIED";
        if (this.publishedAt == null) {
            this.publishedAt = now;
        }
        this.updatedAt = now;
    }

    /** D-42: not shown to cafés any more; the verification stays. */
    public void unpublish(Instant now) {
        this.publishedAt = null;
        this.updatedAt = now;
    }

    /** Marks the profile as changed now. Never touches the dates of prices and availability (S-03): they are not here. */
    public void touch(Instant now) {
        this.updatedAt = now;
    }
}
