package kz.optibuy.catalog.api;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import kz.optibuy.catalog.api.CreateOfferRequest.AttributeRequest;
import kz.optibuy.catalog.service.CatalogProducts.ProductDetail;
import kz.optibuy.catalog.service.SupplierProducts;
import kz.optibuy.catalog.service.SupplierProducts.ProductInput;
import kz.optibuy.catalog.service.SupplierProducts.ProductPick;
import kz.optibuy.identity.AuthenticatedUser;
import kz.optibuy.shared.measure.LocalizedText;
import kz.optibuy.shared.measure.MeasureUnit;

/** The products in a supplier's cabinet: the search before adding an offer, and a new product ({@code docs/api/06-supplier.md}, D-32). */
@RestController
@RequestMapping("/api/organizations/{supplierOrgId}/supplier/products")
class SupplierProductController {

    private final SupplierProducts products;

    SupplierProductController(SupplierProducts products) {
        this.products = products;
    }

    /** {@code q} of at least two characters; the answer is an array of at most {@code size} (20) products. */
    @GetMapping("/search")
    List<ProductPick> search(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID supplierOrgId,
            @RequestParam(name = "q", required = false) String q,
            @RequestParam(name = "categoryId", required = false) UUID categoryId,
            @RequestParam(name = "size", required = false) Integer size, Locale language) {
        return products.search(supplierOrgId, user.id(), q, categoryId, size, language);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    ProductDetail create(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID supplierOrgId,
            @Valid @RequestBody CreateProductRequest body, Locale language) {
        return products.create(supplierOrgId, user.id(), body.toService(), language);
    }

    /** {@code SupplierProductInput}. A missing field is answered by the service, after the access of the user is checked. */
    record CreateProductRequest(UUID categoryId, @NotNull LocalizedText name, String brand, Boolean unbranded,
            @Valid List<AttributeRequest> attributes, MeasureUnit baseUnit, LocalizedText description, UUID imageFileId) {

        ProductInput toService() {
            return new ProductInput(categoryId, name, brand, unbranded, CreateOfferRequest.attributes(attributes), baseUnit, description,
                    imageFileId);
        }
    }
}
