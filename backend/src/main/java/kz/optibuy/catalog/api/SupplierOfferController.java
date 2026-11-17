package kz.optibuy.catalog.api;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import kz.optibuy.catalog.api.OfferIdsRequest.ConfirmActuality;
import kz.optibuy.catalog.api.OfferIdsRequest.Ids;
import kz.optibuy.catalog.service.SupplierOffers;
import kz.optibuy.catalog.service.SupplierOffers.OfferQuery;
import kz.optibuy.catalog.service.SupplierOffers.PublishResult;
import kz.optibuy.catalog.service.SupplierOffers.SupplierOfferView;
import kz.optibuy.identity.AuthenticatedUser;
import kz.optibuy.shared.api.PageResponse;

/** The offers of a supplier in its cabinet ({@code docs/api/06-supplier.md}, "Предложения"). */
@RestController
@RequestMapping("/api/organizations/{supplierOrgId}/supplier/offers")
class SupplierOfferController {

    private final SupplierOffers offers;

    SupplierOfferController(SupplierOffers offers) {
        this.offers = offers;
    }

    /** {@code sort=title|priceUpdatedAt|status}; {@code needsUpdate}: marked, or the term of the price has passed. */
    @GetMapping
    PageResponse<SupplierOfferView> list(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID supplierOrgId,
            @RequestParam(name = "q", required = false) String q,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "categoryId", required = false) UUID categoryId,
            @RequestParam(name = "needsUpdate", defaultValue = "false") boolean needsUpdate,
            @RequestParam(name = "unmatched", defaultValue = "false") boolean unmatched, Pageable pageable,
            Locale language) {
        return PageResponse.from(offers.list(supplierOrgId, user.id(),
                new OfferQuery(q, status, categoryId, needsUpdate, unmatched), pageable, language));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    SupplierOfferView create(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID supplierOrgId,
            @Valid @RequestBody CreateOfferRequest body, Locale language) {
        return offers.create(supplierOrgId, user.id(), body.toService(), language);
    }

    @GetMapping("/{offerId}")
    SupplierOfferView get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID supplierOrgId,
            @PathVariable UUID offerId, Locale language) {
        return offers.get(supplierOrgId, user.id(), offerId, language);
    }

    @PatchMapping("/{offerId}")
    SupplierOfferView update(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID supplierOrgId,
            @PathVariable UUID offerId, @Valid @RequestBody UpdateOfferRequest body, Locale language) {
        return offers.update(supplierOrgId, user.id(), offerId, body.toService(), body.version(), language);
    }

    @PostMapping("/publish")
    PublishResult publish(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID supplierOrgId,
            @Valid @RequestBody Ids body) {
        return offers.publish(supplierOrgId, user.id(), body.offerIds());
    }

    @PostMapping("/archive")
    Map<String, List<UUID>> archive(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID supplierOrgId,
            @Valid @RequestBody Ids body) {
        return Map.of("archived", offers.archive(supplierOrgId, user.id(), body.offerIds()));
    }

    @PostMapping("/confirm-actuality")
    Map<String, List<UUID>> confirmActuality(@AuthenticationPrincipal AuthenticatedUser user,
            @PathVariable UUID supplierOrgId, @Valid @RequestBody ConfirmActuality body) {
        return Map.of("confirmed", offers.confirmActuality(supplierOrgId, user.id(), body.offerIds(),
                body.availability(), body.priceValidUntil()));
    }
}
