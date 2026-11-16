package kz.optibuy.catalog.api;

import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.NotNull;

import kz.optibuy.catalog.persistence.Offer.Availability;

/**
 * The body of the bulk calls of the offers: {@code publish} and {@code archive} take only the ids,
 * {@code confirm-actuality} takes an availability and a term of the price to set too. An empty list or one over the
 * limit is answered {@code 400 VALIDATION_FAILED} by the service.
 */
final class OfferIdsRequest {

    private OfferIdsRequest() {
    }

    record Ids(@NotNull List<UUID> offerIds) {
    }

    record ConfirmActuality(@NotNull List<UUID> offerIds, Availability availability, java.time.LocalDate priceValidUntil) {
    }
}
