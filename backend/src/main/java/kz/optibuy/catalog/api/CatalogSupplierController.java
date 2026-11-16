package kz.optibuy.catalog.api;

import java.util.List;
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
import kz.optibuy.catalog.service.CatalogSuppliers;
import kz.optibuy.catalog.service.CatalogSuppliers.SupplierProfileView;
import kz.optibuy.catalog.service.CatalogSuppliers.SupplierQuery;
import kz.optibuy.catalog.service.CatalogSuppliers.SupplierSummary;
import kz.optibuy.identity.AuthenticatedUser;
import kz.optibuy.shared.api.PageResponse;

/** The suppliers of a café's catalog: the list, the profile, their offers and documents ({@code docs/api/03-catalog.md}). */
@RestController
@RequestMapping("/api/organizations/{organizationId}/catalog/suppliers")
class CatalogSupplierController {

    private final CatalogSuppliers suppliers;
    private final CatalogOffers offers;

    CatalogSupplierController(CatalogSuppliers suppliers, CatalogOffers offers) {
        this.suppliers = suppliers;
        this.offers = offers;
    }

    /** {@code sort=name|updatedAt}, {@code name} by default. */
    @GetMapping
    PageResponse<SupplierSummary> list(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @RequestParam(name = "q", required = false) String q,
            @RequestParam(name = "categoryId", required = false) UUID categoryId,
            @RequestParam(name = "branchId", required = false) UUID branchId,
            @RequestParam(name = "onlyMySuppliers", defaultValue = "false") boolean onlyMySuppliers,
            @RequestParam(name = "verifiedOnly", defaultValue = "false") boolean verifiedOnly, Pageable pageable,
            Locale language) {
        return PageResponse.from(suppliers.list(organizationId, user.id(),
                new SupplierQuery(q, categoryId, branchId, onlyMySuppliers, verifiedOnly), pageable, language));
    }

    @GetMapping("/{supplierId}")
    SupplierProfileView get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID supplierId, @RequestParam(name = "branchId", required = false) UUID branchId,
            Locale language) {
        return suppliers.get(organizationId, user.id(), supplierId, branchId, language);
    }

    @GetMapping("/{supplierId}/offers")
    PageResponse<OfferView> offers(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID supplierId, @RequestParam(name = "q", required = false) String q,
            @RequestParam(name = "categoryId", required = false) UUID categoryId,
            @RequestParam(name = "branchId", required = false) UUID branchId, Pageable pageable, Locale language) {
        return PageResponse.from(offers.ofSupplier(organizationId, user.id(), supplierId, q, categoryId, branchId,
                pageable, language));
    }

    @GetMapping("/{supplierId}/documents")
    List<Object> documents(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID organizationId,
            @PathVariable UUID supplierId) {
        return suppliers.documents(organizationId, user.id(), supplierId);
    }
}
