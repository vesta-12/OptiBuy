package kz.optibuy.catalog.service;

import java.util.UUID;

import kz.optibuy.supplier.SupplierCard;

/**
 * {@code SupplierRef} of {@code docs/api/03-catalog.md}. {@code verificationStatus} says that the right to manage the
 * profile is confirmed, not that the supplier is good (C-09).
 * <p>
 * {@code isMySupplier} (D-35) says that the café marked the supplier as its own ({@code relationships}).
 * {@code isPrivateRecord} is always {@code false}: a café's own supplier records are not built yet (D-27). TEMPORARY.
 */
public record SupplierRef(UUID id, String name, String verificationStatus, boolean managed, boolean isMySupplier,
        boolean isPrivateRecord) {

    static SupplierRef of(SupplierCard card, boolean mine) {
        return new SupplierRef(card.id(), card.name(), card.verificationStatus(), card.managed(), mine, false);
    }
}
