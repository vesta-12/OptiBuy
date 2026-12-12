package kz.optibuy.files.service;

import static kz.optibuy.identity.Permission.CATALOG_MANAGE;
import static kz.optibuy.identity.Permission.ORGANIZATION_READ;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.files.FilePurpose;
import kz.optibuy.files.persistence.StoredFile;
import kz.optibuy.files.persistence.StoredFileRepository;
import kz.optibuy.files.storage.BlobStore;
import kz.optibuy.identity.OrganizationAccess;
import kz.optibuy.shared.api.ApiException;
import kz.optibuy.shared.api.ErrorCodes;
import kz.optibuy.shared.api.FieldValidationException;

/**
 * Upload and download of files (F-FIL-*, D-32). Only {@code PRODUCT_IMAGE} is implemented: any other purpose is
 * {@code 400 VALIDATION_FAILED} until its own task (documents, verification, price lists, logos) arrives.
 * <p>
 * The type of a file is judged by its first bytes, never by the name or the type the client declared.
 */
@Service
public class StoredFiles {

    /** 2 MB for a product picture; the frontend makes it smaller before the upload. */
    public static final long MAX_PRODUCT_IMAGE_BYTES = 2L * 1024 * 1024;

    /** {@code FileRef} of {@code docs/api/07-files.md}. */
    public record FileRef(UUID id, String name, String contentType, long size, FilePurpose purpose, String status,
            Instant uploadedAt) {

        static FileRef of(StoredFile file) {
            return new FileRef(file.getId(), file.getName(), file.getContentType(), file.getSizeBytes(), file.getPurpose(),
                    file.getStatus(), file.getCreatedAt());
        }
    }

    /** What a download needs: the type and the bytes. */
    public record Content(String contentType, byte[] bytes) {
    }

    private final OrganizationAccess access;
    private final StoredFileRepository files;
    private final BlobStore store;
    private final Clock clock;

    StoredFiles(OrganizationAccess access, StoredFileRepository files, BlobStore store, ObjectProvider<Clock> clock) {
        this.access = access;
        this.files = files;
        this.store = store;
        this.clock = clock.getIfAvailable(Clock::systemUTC);
    }

    /**
     * @param declaredSize the size the client announced, or a negative number when unknown: a file that is clearly too large is
     *        refused before it is read
     * @throws ApiException 404 for an organization that is not the user's; 403 without {@code CATALOG_MANAGE};
     *         413 {@code PAYLOAD_TOO_LARGE}; 415 {@code UNSUPPORTED_MEDIA_TYPE}
     * @throws FieldValidationException 400 for a missing file or purpose and for a purpose that cannot be uploaded yet
     */
    @Transactional
    public FileRef upload(UUID organizationId, UUID userId, FilePurpose purpose, String originalName, byte[] bytes) {
        access.require(organizationId, userId, ORGANIZATION_READ);
        if (purpose == null) {
            throw new FieldValidationException("purpose", "VALIDATION.required");
        }
        if (purpose != FilePurpose.PRODUCT_IMAGE) {
            throw new FieldValidationException("purpose", "VALIDATION.filePurposeNotSupported");
        }
        access.require(organizationId, userId, CATALOG_MANAGE);
        return store(organizationId, userId, originalName, bytes);
    }

    /**
     * D-42: a picture that the platform staff uploads for a product. It belongs to no organization (the same rules as for a
     * supplier's picture: the type by the first bytes, up to 2 MB); the caller has checked that the user is staff.
     */
    @Transactional
    public FileRef uploadStaffImage(UUID userId, String originalName, byte[] bytes) {
        return store(null, userId, originalName, bytes);
    }

    private FileRef store(UUID organizationId, UUID userId, String originalName, byte[] bytes) {
        if (bytes == null) {
            throw new FieldValidationException("file", "VALIDATION.required");
        }
        if (bytes.length > MAX_PRODUCT_IMAGE_BYTES) {
            throw tooLarge();
        }
        if (bytes.length == 0) {
            throw new FieldValidationException("file", "VALIDATION.required");
        }
        String contentType = ImageSniffer.contentTypeOf(bytes)
                .orElseThrow(() -> ApiException.of(HttpStatus.UNSUPPORTED_MEDIA_TYPE, ErrorCodes.UNSUPPORTED_MEDIA_TYPE,
                        "Not a JPEG, PNG or WEBP picture"));

        UUID id = UUID.randomUUID();
        // the key of the "db" store is the id of the file, so it never carries anything the client sent
        String key = id.toString();
        StoredFile file = StoredFile.ready(id, organizationId, FilePurpose.PRODUCT_IMAGE, FileNames.clean(originalName, contentType),
                contentType, bytes.length, key, userId, clock.instant());
        files.saveAndFlush(file);
        store.put(key, bytes, contentType);
        return FileRef.of(file);
    }

    /** Reject a file that the client says is too large before the server reads it into memory. */
    public static void requireWithinLimit(long declaredSize) {
        if (declaredSize > MAX_PRODUCT_IMAGE_BYTES) {
            throw tooLarge();
        }
    }

    /**
     * The picture of a product. Any signed-in user may read it: product pictures are not secret.
     *
     * @throws ApiException 404 when there is no such file, it is not a product picture, or its bytes are gone
     */
    @Transactional(readOnly = true)
    public Content productImage(UUID fileId) {
        StoredFile file = files.findById(fileId)
                .filter(found -> found.getPurpose() == FilePurpose.PRODUCT_IMAGE)
                .filter(found -> StoredFile.STATUS_READY.equals(found.getStatus()))
                .orElseThrow(StoredFiles::notFound);
        byte[] bytes = store.get(file.getStorageKey()).orElseThrow(StoredFiles::notFound);
        return new Content(file.getContentType(), bytes);
    }

    private static ApiException tooLarge() {
        return ApiException.of(HttpStatus.CONTENT_TOO_LARGE, ErrorCodes.PAYLOAD_TOO_LARGE, "The picture is over 2 MB");
    }

    private static ApiException notFound() {
        return ApiException.notFound("File not found").withMessage("NOT_FOUND.file");
    }
}
