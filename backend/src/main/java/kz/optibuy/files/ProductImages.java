package kz.optibuy.files;

import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.files.persistence.StoredFile;
import kz.optibuy.files.persistence.StoredFileRepository;
import kz.optibuy.shared.api.FieldValidationException;

/**
 * What other modules may ask about product pictures (D-32): that a file is a ready picture of this organization, and
 * where its content is served. {@code catalog} uses it when a supplier makes a product, so that a product can only
 * point at a picture its own organization uploaded.
 */
@Service
public class ProductImages {

    private final StoredFileRepository files;

    ProductImages(StoredFileRepository files) {
        this.files = files;
    }

    /** The address of the content of a file: {@code /api/files/{fileId}/content}. */
    public static String contentUrl(UUID fileId) {
        return "/api/files/" + fileId + "/content";
    }

    /**
     * Checks that the file is a {@code PRODUCT_IMAGE} of this organization and ready.
     *
     * @param field the name of the field of the request that holds the id, for the error
     * @return the address of the content, to be stored as the {@code imageUrl} of a product
     * @throws FieldValidationException 400 for a file that does not exist, is another organization's, has another
     *         purpose or is not ready: the same answer for each, so a foreign file id reveals nothing
     */
    @Transactional(readOnly = true)
    public String requireOwnReadyImage(UUID organizationId, UUID fileId, String field) {
        StoredFile file = files.findById(fileId)
                .filter(found -> found.getOrganizationId().equals(organizationId))
                .filter(found -> found.getPurpose() == FilePurpose.PRODUCT_IMAGE)
                .filter(found -> StoredFile.STATUS_READY.equals(found.getStatus()))
                .orElseThrow(() -> new FieldValidationException(field, "VALIDATION.imageNotAvailable"));
        return contentUrl(file.getId());
    }
}
