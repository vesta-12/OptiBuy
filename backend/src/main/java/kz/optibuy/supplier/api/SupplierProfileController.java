package kz.optibuy.supplier.api;

import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import kz.optibuy.identity.AuthenticatedUser;
import kz.optibuy.supplier.service.SupplierProfileService;

/** The profile of a supplier in its cabinet ({@code docs/api/06-supplier.md}, "Профиль и обзор"). */
@RestController
@RequestMapping("/api/organizations/{supplierOrgId}/supplier/profile")
class SupplierProfileController {

    private final SupplierProfileService profile;

    SupplierProfileController(SupplierProfileService profile) {
        this.profile = profile;
    }

    @GetMapping
    SupplierProfileResponse get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID supplierOrgId) {
        return SupplierProfileResponse.of(profile.get(supplierOrgId, user.id()));
    }

    @PatchMapping
    SupplierProfileResponse update(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID supplierOrgId,
            @Valid @RequestBody UpdateSupplierProfileRequest body) {
        return SupplierProfileResponse.of(profile.update(supplierOrgId, user.id(), body.toService(), body.version()));
    }
}
