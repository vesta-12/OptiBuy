package kz.optibuy.catalog;

import java.util.UUID;

/** What a cart can still show of an offer that is not visible any more: who sells it, the product and the title. */
public record OfferStub(UUID offerId, UUID supplierId, UUID productId, String title, String brand) {
}
