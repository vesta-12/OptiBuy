package kz.optibuy.catalog.api;

import java.util.Locale;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import kz.optibuy.catalog.service.CatalogOffers;
import kz.optibuy.catalog.service.CatalogOffers.OfferView;
import kz.optibuy.catalog.service.CatalogOffers.ProductOffersQuery;
import kz.optibuy.identity.AuthenticatedUser;
import kz.optibuy.shared.api.PageResponse;

/** The offers of a café's catalog: for a product and one by one ({@code docs/api/03-catalog.md}). */
@RestController
@RequestMapping("/api/organizations/{organizationId}/catalog")
class CatalogOfferController {

    private final CatalogOffers offers;

    CatalogOfferController(CatalogOffers offers) {
        this.offers = offers;
    }

    /** {@code sort=unitPrice|supplierName|priceUpdatedAt}, {@code unitPrice} by default. */
    @GetMapping("/products/{productId}/offers")
    PageResponse<OfferView> ofProduct(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID productId, @RequestParam(name = "branchId", required = false) UUID branchId,
            @RequestParam(name = "includeUnsuitable", defaultValue = "false") boolean includeUnsuitable,
            @RequestParam(name = "onlyMySuppliers", defaultValue = "false") boolean onlyMySuppliers, Pageable pageable,
            Locale language) {
        return PageResponse.from(offers.ofProduct(organizationId, user.id(), productId,
                new ProductOffersQuery(branchId, includeUnsuitable, onlyMySuppliers), pageable, language));
    }

    @GetMapping("/offers/{offerId}")
    OfferView get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID offerId, @RequestParam(name = "branchId", required = false) UUID branchId, Locale language) {
        return offers.get(organizationId, user.id(), offerId, branchId, language);
    }
}
