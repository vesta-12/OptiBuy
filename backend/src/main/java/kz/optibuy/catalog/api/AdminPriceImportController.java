package kz.optibuy.catalog.api;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import kz.optibuy.catalog.api.PriceImportRequests.Bulk;
import kz.optibuy.catalog.api.PriceImportRequests.Mapping;
import kz.optibuy.catalog.api.PriceImportRequests.Publish;
import kz.optibuy.catalog.api.PriceImportRequests.Row;
import kz.optibuy.catalog.service.PriceImports;
import kz.optibuy.catalog.service.PriceImports.BulkResult;
import kz.optibuy.catalog.service.PriceImports.ImportRowView;
import kz.optibuy.catalog.service.PriceImports.PriceImportView;
import kz.optibuy.identity.AuthenticatedUser;
import kz.optibuy.shared.api.ApiException;
import kz.optibuy.shared.api.ErrorCodes;
import kz.optibuy.shared.api.PageResponse;
import kz.optibuy.shared.idempotency.Idempotency;
import kz.optibuy.shared.idempotency.IdempotentRequest;
import kz.optibuy.staff.StaffAccess;

/**
 * The price lists of a supplier that nobody manages yet, imported by an operator ({@code docs/api/08-admin.md},
 * "Предложения, импорт и условия доставки от имени профиля"; F-OPS-05). Only the operator reaches these paths; anybody
 * else, and a supplier that manages itself, gets {@code 404}.
 */
@RestController
@RequestMapping("/api/admin/suppliers/{supplierId}/price-imports")
class AdminPriceImportController {

    private final PriceImports imports;
    private final Idempotency idempotency;
    private final StaffAccess staff;

    AdminPriceImportController(PriceImports imports, Idempotency idempotency, StaffAccess staff) {
        this.imports = imports;
        this.idempotency = idempotency;
        this.staff = staff;
    }

    @GetMapping
    PageResponse<PriceImportView> list(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID supplierId,
            Pageable pageable) {
        return PageResponse.from(imports.list(user.id(), supplierId, pageable));
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    PriceImportView upload(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID supplierId,
            @RequestPart("file") MultipartFile file, Locale language) {
        // before the size of the file is judged: a user who is not staff learns nothing of this path
        staff.requireOperator(user.id());
        byte[] content;
        try {
            if (file.getSize() > PriceImports.MAX_FILE_BYTES) {
                throw ApiException.of(HttpStatus.CONTENT_TOO_LARGE, ErrorCodes.PAYLOAD_TOO_LARGE, "The price list is over the limit");
            }
            content = file.getBytes();
        } catch (IOException unreadable) {
            throw ApiException.badRequest(ErrorCodes.BAD_REQUEST, "The file could not be read");
        }
        return imports.upload(user.id(), supplierId, file.getOriginalFilename(), content, language);
    }

    @GetMapping("/{importId}")
    PriceImportView get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID supplierId,
            @PathVariable UUID importId) {
        return imports.get(user.id(), supplierId, importId);
    }

    @PutMapping("/{importId}/mapping")
    PriceImportView changeMapping(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID supplierId,
            @PathVariable UUID importId, @Valid @RequestBody Mapping body) {
        return imports.changeMapping(user.id(), supplierId, importId, body.sheet(), body.headerRow(), body.mapping(),
                body.version());
    }

    @GetMapping("/{importId}/rows")
    PageResponse<ImportRowView> rows(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID supplierId,
            @PathVariable UUID importId, @RequestParam(name = "status", required = false) List<String> status,
            @RequestParam(name = "issue", required = false) String issue, Pageable pageable, Locale language) {
        return PageResponse.from(imports.rows(user.id(), supplierId, importId, status, issue, pageable, language));
    }

    @PatchMapping("/{importId}/rows/{rowId}")
    ImportRowView changeRow(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID supplierId,
            @PathVariable UUID importId, @PathVariable UUID rowId, @Valid @RequestBody Row body, Locale language) {
        return imports.changeRow(user.id(), supplierId, importId, rowId, body.toService(), body.version(), language);
    }

    @PostMapping("/{importId}/rows/bulk")
    BulkResult changeRows(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID supplierId,
            @PathVariable UUID importId, @Valid @RequestBody Bulk body) {
        return imports.changeRows(user.id(), supplierId, importId, body.rowIds(), body.operation());
    }

    /** Needs an {@code Idempotency-Key}: the same key and body give the same answer, and the offers are written once. */
    @PostMapping("/{importId}/publish")
    ResponseEntity<byte[]> publish(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID supplierId,
            @PathVariable UUID importId, @Valid @RequestBody Publish body, HttpServletRequest http) {
        return idempotency.execute(IdempotentRequest.from(http, user.id(), "catalog.admin-import-publish"),
                () -> staff.requireOperator(user.id()),
                () -> ResponseEntity.ok(imports.publish(user.id(), supplierId, importId, body.version())));
    }

    @DeleteMapping("/{importId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void cancel(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID supplierId, @PathVariable UUID importId) {
        imports.cancel(user.id(), supplierId, importId);
    }
}
