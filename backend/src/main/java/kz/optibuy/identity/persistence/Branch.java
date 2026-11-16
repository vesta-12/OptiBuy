package kz.optibuy.identity.persistence;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.annotations.UuidGenerator;

/**
 * A branch of a café: a delivery point. It is never deleted, only archived, because purchases refer to it.
 * The organization is held as an id: nothing here needs the organization itself, and a branch is always
 * looked up by its id <em>and</em> the organization id.
 */
@Entity
@Table(name = "branch")
public class Branch {

    @Id
    @GeneratedValue
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(nullable = false, length = 200)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private City city;

    @Column(nullable = false, length = 200)
    private String street;

    @Column(nullable = false, length = 50)
    private String building;

    @Column(length = 50)
    private String unit;

    @Column(name = "address_comment", length = 500)
    private String addressComment;

    @Column(precision = 9, scale = 6)
    private BigDecimal latitude;

    @Column(precision = 9, scale = 6)
    private BigDecimal longitude;

    @Column(name = "delivery_zone_id")
    private UUID deliveryZoneId;

    @Column(name = "contact_name", length = 200)
    private String contactName;

    @Column(name = "contact_phone", length = 32)
    private String contactPhone;

    @Column(name = "delivery_notes", length = 1000)
    private String deliveryNotes;

    @Column(name = "is_default", nullable = false)
    private boolean defaultBranch;

    @Column(nullable = false)
    private boolean archived;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    protected Branch() {
    }

    public Branch(UUID organizationId, String name) {
        this.organizationId = organizationId;
        this.name = name;
    }

    /** The address as a whole; {@code latitude} and {@code longitude} are both set or both {@code null}. */
    public void changeAddress(City city, String street, String building, String unit, String comment,
            BigDecimal latitude, BigDecimal longitude) {
        this.city = city;
        this.street = street;
        this.building = building;
        this.unit = unit;
        this.addressComment = comment;
        this.latitude = latitude;
        this.longitude = longitude;
    }

    public void rename(String newName) {
        this.name = newName;
    }

    public void assignDeliveryZone(UUID zoneId) {
        this.deliveryZoneId = zoneId;
    }

    public void changeContact(String contactName, String contactPhone, String deliveryNotes) {
        this.contactName = contactName;
        this.contactPhone = contactPhone;
        this.deliveryNotes = deliveryNotes;
    }

    public void makeDefault() {
        this.defaultBranch = true;
    }

    public void clearDefault() {
        this.defaultBranch = false;
    }

    /** An archived branch is never the default one (a CHECK of the table says the same). */
    public void archive() {
        this.archived = true;
        this.defaultBranch = false;
    }

    public void restore() {
        this.archived = false;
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

    public City getCity() {
        return city;
    }

    public String getStreet() {
        return street;
    }

    public String getBuilding() {
        return building;
    }

    public String getUnit() {
        return unit;
    }

    public String getAddressComment() {
        return addressComment;
    }

    public BigDecimal getLatitude() {
        return latitude;
    }

    public BigDecimal getLongitude() {
        return longitude;
    }

    public UUID getDeliveryZoneId() {
        return deliveryZoneId;
    }

    public String getContactName() {
        return contactName;
    }

    public String getContactPhone() {
        return contactPhone;
    }

    public String getDeliveryNotes() {
        return deliveryNotes;
    }

    public boolean isDefaultBranch() {
        return defaultBranch;
    }

    public boolean isArchived() {
        return archived;
    }

    public long getVersion() {
        return version;
    }
}
