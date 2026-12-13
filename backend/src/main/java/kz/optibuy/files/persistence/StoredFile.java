package kz.optibuy.files.persistence;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import kz.optibuy.files.FilePurpose;

/** The record of an uploaded file; the bytes are in the store ({@code kz.optibuy.files.storage.BlobStore}). Never changed after the upload. */
@Entity
@Table(name = "stored_file")
public class StoredFile {

    public static final String STATUS_READY = "READY";

    @Id
    private UUID id;

    /** {@code null} for a picture that the platform staff uploaded (D-42). */
    @Column(name = "organization_id", updatable = false)
    private UUID organizationId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 32)
    private FilePurpose purpose;

    @Column(nullable = false, updatable = false, length = 255)
    private String name;

    @Column(name = "content_type", nullable = false, updatable = false, length = 100)
    private String contentType;

    @Column(name = "size_bytes", nullable = false, updatable = false)
    private long sizeBytes;

    @Column(nullable = false, length = 16)
    private String status;

    @Column(name = "storage_key", nullable = false, updatable = false, length = 200)
    private String storageKey;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected StoredFile() {
    }

    /** A file whose bytes are stored and checked: {@code READY} at once (there is no processing step yet). */
    public static StoredFile ready(UUID id, UUID organizationId, FilePurpose purpose, String name, String contentType,
            long sizeBytes, String storageKey, UUID createdBy, Instant now) {
        StoredFile file = new StoredFile();
        file.id = id;
        file.organizationId = organizationId;
        file.purpose = purpose;
        file.name = name;
        file.contentType = contentType;
        file.sizeBytes = sizeBytes;
        file.status = STATUS_READY;
        file.storageKey = storageKey;
        file.createdBy = createdBy;
        file.createdAt = now;
        return file;
    }

    public UUID getId() {
        return id;
    }

    public UUID getOrganizationId() {
        return organizationId;
    }

    public FilePurpose getPurpose() {
        return purpose;
    }

    public String getName() {
        return name;
    }

    public String getContentType() {
        return contentType;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public String getStatus() {
        return status;
    }

    public String getStorageKey() {
        return storageKey;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
