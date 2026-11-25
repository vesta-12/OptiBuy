package kz.optibuy.procurement;

import java.util.UUID;

/**
 * A cafe put an offer of a supplier into its cart or changed its quantity (D-40). Published inside the transaction of the
 * cart; a listener that writes anything does it after the commit and in a transaction of its own.
 */
public record CartLineAdded(UUID cafeOrganizationId, UUID supplierId, UUID offerId) {
}
