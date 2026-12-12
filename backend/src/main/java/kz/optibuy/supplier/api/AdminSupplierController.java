package kz.optibuy.supplier.api;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import kz.optibuy.identity.AuthenticatedUser;
import kz.optibuy.shared.api.FieldValidationException;
import kz.optibuy.shared.api.PageResponse;
import kz.optibuy.shared.measure.LocalizedText;
import kz.optibuy.supplier.SupplierContact;
import kz.optibuy.supplier.api.SupplierProfileResponse.AddressResponse;
import kz.optibuy.supplier.service.AdminSuppliers;
import kz.optibuy.supplier.service.AdminSuppliers.AdminSupplier;
import kz.optibuy.supplier.service.AdminSuppliers.SupplierChanges;
import kz.optibuy.supplier.service.AdminSuppliers.SupplierQuery;
import tools.jackson.databind.JsonNode;

/** The suppliers of the admin panel ({@code docs/api/12-platform-admin.md}, "Поставщики"; D-42). Staff only: anybody else gets 404. */
@RestController
@RequestMapping("/api/admin/suppliers")
class AdminSupplierController {

    private final AdminSuppliers suppliers;

    AdminSupplierController(AdminSuppliers suppliers) {
        this.suppliers = suppliers;
    }

    /** {@code AdminSupplier}; the address has the shape of the cabinet's profile. */
    record AdminSupplierResponse(UUID id, UUID organizationId, String name, String legalName, String bin, LocalizedText description,
            List<SupplierContact> contacts, AddressResponse address, List<UUID> categoryIds, String verificationStatus,
            Instant publishedAt, boolean isDemo, Instant createdAt, Instant updatedAt, long version) {

        static AdminSupplierResponse of(AdminSupplier supplier) {
            return new AdminSupplierResponse(supplier.id(), supplier.organizationId(), supplier.name(), supplier.legalName(),
                    supplier.bin(), supplier.description(), supplier.contacts(), AddressResponse.of(supplier.address()),
                    supplier.categoryIds(), supplier.verificationStatus(), supplier.publishedAt(), supplier.isDemo(),
                    supplier.createdAt(), supplier.updatedAt(), supplier.version());
        }
    }

    /** The fields that can be sent as {@code null} are read as JSON: a missing one is "keep", a {@code null} is "clear". */
    record UpdateRequest(JsonNode name, JsonNode legalName, JsonNode bin, JsonNode description, List<UUID> categoryIds,
            List<SupplierContact> contacts, JsonNode address, Long version) {

        SupplierChanges toChanges() {
            var profile = new UpdateSupplierProfileRequest(description, categoryIds, contacts, address, null, version).toService();
            return new SupplierChanges(jsonText("name", name), jsonText("legalName", legalName), jsonText("bin", bin), profile);
        }

        private static Optional<String> jsonText(String field, JsonNode node) {
            if (node == null) {
                return null;
            }
            if (node.isNull()) {
                return Optional.empty();
            }
            if (!node.isString()) {
                throw new FieldValidationException(field, "VALIDATION.invalid");
            }
            return Optional.of(node.asString());
        }
    }

    @GetMapping
    PageResponse<AdminSupplierResponse> list(@AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(name = "q", required = false) String q, @RequestParam(name = "published", required = false) Boolean published,
            @RequestParam(name = "demo", required = false) Boolean demo,
            @RequestParam(name = "organizationId", required = false) UUID organizationId, Pageable pageable) {
        return PageResponse.from(suppliers.list(user.id(), new SupplierQuery(q, published, demo, organizationId), pageable),
                AdminSupplierResponse::of);
    }

    @GetMapping("/{id}")
    AdminSupplierResponse get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable("id") UUID supplierId) {
        return AdminSupplierResponse.of(suppliers.get(user.id(), supplierId));
    }

    @PatchMapping("/{id}")
    AdminSupplierResponse update(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable("id") UUID supplierId,
            @RequestBody UpdateRequest body) {
        return AdminSupplierResponse.of(suppliers.update(user.id(), supplierId, body.toChanges(), body.version()));
    }

    @PostMapping("/{id}/publish")
    AdminSupplierResponse publish(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable("id") UUID supplierId) {
        return AdminSupplierResponse.of(suppliers.publish(user.id(), supplierId));
    }

    @PostMapping("/{id}/hide")
    AdminSupplierResponse hide(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable("id") UUID supplierId) {
        return AdminSupplierResponse.of(suppliers.hide(user.id(), supplierId));
    }
}
