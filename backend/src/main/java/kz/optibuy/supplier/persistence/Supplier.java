package kz.optibuy.supplier.persistence;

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

/**
 * A supplier profile. The supplier edits only what the cabinet shows: description, categories and contacts.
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

    /** Marks the profile as changed now. Never touches the dates of prices and availability (S-03): they are not here. */
    public void touch(Instant now) {
        this.updatedAt = now;
    }
}
