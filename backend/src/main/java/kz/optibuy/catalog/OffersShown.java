package kz.optibuy.catalog;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * A cafe was shown these offers on the page of a product (D-40), by supplier. Published after the read has succeeded, only
 * for a cafe, and only for the offers of the page that was answered, never for the whole list.
 */
public record OffersShown(UUID cafeOrganizationId, Map<UUID, Set<UUID>> offerIdsBySupplier) {

    public OffersShown {
        offerIdsBySupplier = Map.copyOf(offerIdsBySupplier);
    }
}
