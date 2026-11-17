package kz.optibuy.catalog;

import java.util.UUID;

import kz.optibuy.shared.measure.PackSpec;
import kz.optibuy.shared.measure.Price;
import kz.optibuy.shared.measure.Tri;

/**
 * What a calculation needs to know about one offer that a café may see (M-08). {@code price} may be unknown, and so
 * may {@code availability} ({@code CONFIRMED | UNKNOWN | ABSENT}): the caller must never take either for a value.
 *
 * @param snapshot the offer as the café catalog shows it ({@code Offer} of {@code docs/api/03-catalog.md}), ready to
 *        be written as JSON into the result of a calculation; opaque to the caller
 * @param matchStatus {@code EXACT} or {@code null}: offers that need confirmation or are analogs are never given
 * @param zoneCoverage whether the supplier delivers to the zone of the branch that was asked about
 */
public record SolverOfferData(UUID offerId, UUID supplierId, UUID productId, String brand, PackSpec pack, Price price,
        String availability, String matchStatus, Tri zoneCoverage, Object snapshot) {
}
