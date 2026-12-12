package kz.optibuy.catalog.api;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import kz.optibuy.catalog.service.AdminProducts;
import kz.optibuy.catalog.service.AdminProducts.AdminProduct;
import kz.optibuy.catalog.service.AdminProducts.ProductMergeResult;
import kz.optibuy.catalog.service.AdminProducts.ProductQuery;
import kz.optibuy.catalog.service.AdminProducts.ProductChanges;
import kz.optibuy.catalog.service.AdminProducts.ProductInput;
import kz.optibuy.catalog.service.AdminProducts.Synonyms;
import kz.optibuy.catalog.service.SupplierOffers.AttributeInput;
import kz.optibuy.files.ProductImages;
import kz.optibuy.identity.AuthenticatedUser;
import kz.optibuy.shared.api.ApiException;
import kz.optibuy.shared.api.ErrorCodes;
import kz.optibuy.shared.api.FieldValidationException;
import kz.optibuy.shared.measure.LocalizedText;
import kz.optibuy.shared.measure.MeasureUnit;
import tools.jackson.databind.JsonNode;
import kz.optibuy.shared.api.PageResponse;

/**
 * The moderation of products that suppliers made ({@code docs/api/08-admin.md}, "Товары"; D-32). Only the operator reaches
 * these paths; anybody else gets {@code 404}. The staff check is the first thing the service does.
 */
@RestController
@RequestMapping("/api/admin/products")
class AdminProductController {

    private final AdminProducts products;

    AdminProductController(AdminProducts products) {
        this.products = products;
    }

    /** {@code sort=name|createdAt|updatedAt|offersCount}, {@code name,asc} by default; the queue is {@code reviewStatus=UNREVIEWED&sort=createdAt}. */
    @GetMapping
    PageResponse<AdminProduct> list(@AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(name = "q", required = false) String q,
            @RequestParam(name = "categoryId", required = false) UUID categoryId,
            @RequestParam(name = "reviewStatus", required = false) String reviewStatus,
            @RequestParam(name = "originKind", required = false) String originKind,
            @RequestParam(name = "archived", defaultValue = "false") boolean archived, Pageable pageable) {
        return PageResponse.from(products.list(user.id(), new ProductQuery(q, categoryId, reviewStatus, originKind, archived),
                pageable));
    }

    @PostMapping("/{id}/verify")
    AdminProduct verify(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID id) {
        return products.verify(user.id(), id);
    }

    @PostMapping("/{id}/merge")
    ProductMergeResult merge(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID id,
            @RequestBody MergeRequest body) {
        return products.merge(user.id(), id, body.intoProductId(), body.version(), Boolean.TRUE.equals(body.allowBrandMismatch()));
    }

    /** {@code {intoProductId, version, allowBrandMismatch?}}; a missing field is judged by the service, after the user is known to be an operator. */
    record MergeRequest(UUID intoProductId, Long version, Boolean allowBrandMismatch) {
    }

    // ------------------------------------------------------------------------------------------------- D-42

    @GetMapping("/{id}")
    AdminProduct get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID id) {
        return products.get(user.id(), id);
    }

    /** {@code brand} must be there; {@code null} is a product without a brand (D-34). */
    record CreateRequest(LocalizedText name, UUID categoryId, JsonNode brand, MeasureUnit baseUnit, List<AttributeInput> attributes,
            Synonyms synonyms, LocalizedText description, Boolean isDemo) {
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    AdminProduct create(@AuthenticationPrincipal AuthenticatedUser user, @RequestBody CreateRequest body) {
        return products.create(user.id(), new ProductInput(body.name(), body.categoryId(), jsonText("brand", body.brand()),
                body.brand() != null, body.baseUnit(), body.attributes(), body.synonyms(), body.description(),
                Boolean.TRUE.equals(body.isDemo())));
    }

    /** Every field of the change is optional; {@code brand} and {@code description} sent as {@code null} clear the value. */
    record UpdateRequest(LocalizedText name, UUID categoryId, JsonNode brand, MeasureUnit baseUnit, List<AttributeInput> attributes,
            Synonyms synonyms, JsonNode description, Long version) {
    }

    @PatchMapping("/{id}")
    AdminProduct update(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID id, @RequestBody UpdateRequest body) {
        Optional<String> brand = body.brand() == null ? null : Optional.ofNullable(jsonText("brand", body.brand()));
        Optional<LocalizedText> description = null;
        if (body.description() != null) {
            if (body.description().isNull()) {
                description = Optional.empty();
            } else if (body.description().isObject()) {
                description = Optional.of(new LocalizedText(jsonText("description.ru", body.description().get("ru")),
                        jsonText("description.kk", body.description().get("kk"))));
            } else {
                throw new FieldValidationException("description", "VALIDATION.invalid");
            }
        }
        return products.update(user.id(), id, new ProductChanges(body.name(), body.categoryId(), brand, body.baseUnit(),
                body.attributes(), body.synonyms(), description), body.version());
    }

    @PostMapping(value = "/{id}/image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    AdminProduct image(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID id,
            @RequestPart(name = "file", required = false) MultipartFile file) {
        byte[] bytes = null;
        String name = null;
        if (file != null) {
            // before the whole file is read into memory
            ProductImages.requireWithinLimit(file.getSize());
            name = file.getOriginalFilename();
            try {
                bytes = file.getBytes();
            } catch (IOException unreadable) {
                throw ApiException.badRequest(ErrorCodes.BAD_REQUEST, "The file could not be read");
            }
        }
        return products.setImage(user.id(), id, name, bytes);
    }

    @PostMapping("/{id}/archive")
    AdminProduct archive(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID id) {
        return products.archive(user.id(), id);
    }

    @PostMapping("/{id}/restore")
    AdminProduct restore(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID id) {
        return products.restore(user.id(), id);
    }

    private static String jsonText(String field, JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isString()) {
            throw new FieldValidationException(field, "VALIDATION.invalid");
        }
        return node.asString();
    }
}
