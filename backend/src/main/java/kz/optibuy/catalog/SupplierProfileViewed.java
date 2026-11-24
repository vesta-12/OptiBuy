package kz.optibuy.catalog;

import java.util.UUID;

/**
 * A cafe opened the profile of a published supplier (D-40). Published after the read has succeeded, only for a cafe: a
 * supplier or an operator never produces it. Whoever listens must not make the read fail or wait for anything slow.
 */
public record SupplierProfileViewed(UUID supplierId, UUID cafeOrganizationId) {
}
