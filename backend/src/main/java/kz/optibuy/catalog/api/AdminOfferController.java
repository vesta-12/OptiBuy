package kz.optibuy.catalog.api;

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

import kz.optibuy.catalog.persistence.Offer.Availability;
import kz.optibuy.catalog.service.AdminOffers;
import kz.optibuy.catalog.service.AdminOffers.AdminOffer;
import kz.optibuy.catalog.service.AdminOffers.OfferChanges;
import kz.optibuy.catalog.service.AdminOffers.OfferQuery;
import kz.optibuy.identity.AuthenticatedUser;
import kz.optibuy.shared.api.FieldValidationException;
import kz.optibuy.shared.api.InvalidValueException;
import kz.optibuy.shared.api.PageResponse;
import kz.optibuy.shared.money.Money;
import tools.jackson.databind.JsonNode;

/** The public offers of the admin panel ({@code docs/api/12-platform-admin.md}, "Предложения"; D-42). Staff only: anybody else gets 404. */
@RestController
@RequestMapping("/api/admin/offers")
class AdminOfferController {

    private final AdminOffers offers;

    AdminOfferController(AdminOffers offers) {
        this.offers = offers;
    }

    /** {@code price} is {@code {amount, currency: 'KZT'}}; {@code productId} sent as {@code null} unbinds the offer. */
    record UpdateRequest(String title, JsonNode price, Availability availability, JsonNode productId, Long version) {

        OfferChanges toChanges() {
            return new OfferChanges(title, money(), availability, product());
        }

        private Money money() {
            if (price == null) {
                return null;
            }
            if (!price.isObject() || !price.has("amount") || !price.get("amount").isString() && !price.get("amount").isNumber()) {
                throw new FieldValidationException("price.amount", "VALIDATION.invalid");
            }
            JsonNode currency = price.get("currency");
            if (currency == null || !currency.isString() || !Money.KZT.equals(currency.asString())) {
                throw new FieldValidationException("price.currency", "VALIDATION.invalid");
            }
            try {
                return Money.of(new java.math.BigDecimal(price.get("amount").asString()), Money.KZT);
            } catch (NumberFormatException | InvalidValueException invalid) {
                throw new FieldValidationException("price.amount", "VALIDATION.invalid");
            }
        }

        private Optional<UUID> product() {
            if (productId == null) {
                return null;
            }
            if (productId.isNull()) {
                return Optional.empty();
            }
            try {
                return Optional.of(UUID.fromString(productId.asString()));
            } catch (IllegalArgumentException invalid) {
                throw new FieldValidationException("productId", "VALIDATION.invalid");
            }
        }
    }

    @GetMapping
    PageResponse<AdminOffer> list(@AuthenticationPrincipal AuthenticatedUser user, @RequestParam(name = "q", required = false) String q,
            @RequestParam(name = "supplierId", required = false) UUID supplierId,
            @RequestParam(name = "productId", required = false) UUID productId,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "problem", required = false) String problem, Pageable pageable) {
        return PageResponse.from(offers.list(user.id(), new OfferQuery(q, supplierId, productId, status, problem), pageable));
    }

    @GetMapping("/{offerId}")
    AdminOffer get(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID offerId) {
        return offers.get(user.id(), offerId);
    }

    @PatchMapping("/{offerId}")
    AdminOffer update(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID offerId, @RequestBody UpdateRequest body) {
        return offers.update(user.id(), offerId, body.toChanges(), body.version());
    }

    @PostMapping("/{offerId}/archive")
    AdminOffer archive(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID offerId) {
        return offers.archive(user.id(), offerId);
    }

    @PostMapping("/{offerId}/publish")
    AdminOffer publish(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable UUID offerId) {
        return offers.publish(user.id(), offerId);
    }
}
