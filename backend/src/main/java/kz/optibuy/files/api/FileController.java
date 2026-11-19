package kz.optibuy.files.api;

import java.io.IOException;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import kz.optibuy.files.FilePurpose;
import kz.optibuy.files.service.StoredFiles;
import kz.optibuy.files.service.StoredFiles.FileRef;
import kz.optibuy.identity.AuthenticatedUser;
import kz.optibuy.shared.api.ApiException;
import kz.optibuy.shared.api.ErrorCodes;

/** Upload of a file of an organization ({@code docs/api/07-files.md}); only product pictures so far (D-32). */
@RestController
@RequestMapping("/api/organizations/{organizationId}/files")
class FileController {

    private final StoredFiles files;

    FileController(StoredFiles files) {
        this.files = files;
    }

    /**
     * A {@code purpose} that is not in {@code FilePurpose} is {@code 400 MALFORMED_REQUEST}. A file and a purpose are
     * judged in the service, after the access of the user is.
     */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    FileRef upload(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @RequestParam(name = "purpose", required = false) String purpose,
            @RequestPart(name = "file", required = false) MultipartFile file) {
        FilePurpose kind = purpose == null || purpose.isBlank() ? null : purposeOf(purpose);
        byte[] bytes = null;
        String name = null;
        if (file != null) {
            // before the whole file is read into memory
            StoredFiles.requireWithinLimit(file.getSize());
            name = file.getOriginalFilename();
            try {
                bytes = file.getBytes();
            } catch (IOException unreadable) {
                throw ApiException.badRequest(ErrorCodes.BAD_REQUEST, "The file could not be read");
            }
        }
        return files.upload(organizationId, user.id(), kind, name, bytes);
    }

    private static FilePurpose purposeOf(String text) {
        try {
            return FilePurpose.valueOf(text.strip());
        } catch (IllegalArgumentException unknown) {
            throw ApiException.badRequest(ErrorCodes.MALFORMED_REQUEST, "Unknown purpose of a file");
        }
    }
}
