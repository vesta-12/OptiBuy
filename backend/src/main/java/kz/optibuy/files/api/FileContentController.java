package kz.optibuy.files.api;

import java.util.UUID;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import kz.optibuy.files.service.StoredFiles;
import kz.optibuy.files.service.StoredFiles.Content;

/**
 * The content of a product picture. Any signed-in user may read it (the picture of a product is not secret); the file
 * id is random and the answer is a picture or {@code 404}, nothing else is revealed (D-32).
 */
@RestController
class FileContentController {

    private static final String CACHE = "private, max-age=31536000, immutable";

    private final StoredFiles files;

    FileContentController(StoredFiles files) {
        this.files = files;
    }

    @GetMapping("/api/files/{fileId}/content")
    ResponseEntity<byte[]> content(@PathVariable UUID fileId) {
        Content content = files.productImage(fileId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(content.contentType()))
                .header(HttpHeaders.CACHE_CONTROL, CACHE)
                .header("X-Content-Type-Options", "nosniff")
                .contentLength(content.bytes().length)
                .body(content.bytes());
    }
}
