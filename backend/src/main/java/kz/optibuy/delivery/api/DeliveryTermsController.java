package kz.optibuy.delivery.api;

import java.util.Locale;
import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import kz.optibuy.delivery.service.DeliveryTermsService;
import kz.optibuy.identity.AuthenticatedUser;

/** The delivery terms of a supplier in its cabinet ({@code docs/api/06-supplier.md}, "Условия доставки"). */
@RestController
@RequestMapping("/api/organizations/{supplierOrgId}/supplier/delivery-terms")
class DeliveryTermsController {

    private final DeliveryTermsService deliveryTerms;

    DeliveryTermsController(DeliveryTermsService deliveryTerms) {
        this.deliveryTerms = deliveryTerms;
    }

    @GetMapping
    DeliveryTermsResponse get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID supplierOrgId,
            Locale language) {
        return DeliveryTermsResponse.of(deliveryTerms.get(supplierOrgId, user.id()), language);
    }

    @PutMapping
    DeliveryTermsResponse replace(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID supplierOrgId,
            @Valid @RequestBody ReplaceDeliveryTermsRequest body, Locale language) {
        return DeliveryTermsResponse.of(
                deliveryTerms.replace(supplierOrgId, user.id(), body.toService(), body.version()), language);
    }
}
