package kz.optibuy.catalog.service;

import java.util.UUID;

import kz.optibuy.supplier.SupplierCard;

/**
 * {@code SupplierRef} of {@code docs/api/03-catalog.md}. {@code verificationStatus} says that the right to manage the
 * profile is confirmed, not that the supplier is good (C-09).
 * <p>
 * {@code isMySupplier} and {@code isPrivateRecord} are always {@code false}: "my suppliers" and a café's own supplier
 * records belong to {@code relationships}, which the MVP week does not build (D-27). TEMPORARY: when it arrives,
 * {@code isMySupplier} comes from {@code SupplierRelationLookup}.
 */
public record SupplierRef(UUID id, String name, String verificationStatus, boolean managed, boolean isMySupplier,
        boolean isPrivateRecord) {

    static SupplierRef of(SupplierCard card) {
        return new SupplierRef(card.id(), card.name(), card.verificationStatus(), card.managed(), false, false);
    }
}
