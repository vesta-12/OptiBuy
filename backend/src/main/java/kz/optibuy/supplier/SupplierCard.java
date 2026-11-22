package kz.optibuy.supplier;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import kz.optibuy.shared.measure.DataSource;
import kz.optibuy.shared.measure.LocalizedText;

/**
 * A supplier profile as the modules above {@code supplier} see it. {@code organizationId} is {@code null} for a
 * record that no supplier manages (created by an operator); {@code publishedAt} is {@code null} until an operator
 * has published the profile ({@code D-07}, {@code D-27}). {@code address} is {@code null} until the supplier gives one ({@code D-37}).
 */
public record SupplierCard(UUID id, UUID organizationId, String name, String legalName, String bin,
        LocalizedText description, List<SupplierContact> contacts, List<UUID> categoryIds,
        String verificationStatus, Instant publishedAt, DataSource source, boolean isDemo, Instant updatedAt,
        SupplierAddress address) {

    public SupplierCard {
        contacts = List.copyOf(contacts);
        categoryIds = List.copyOf(categoryIds);
    }

    /** A supplier manages the profile itself. */
    public boolean managed() {
        return organizationId != null;
    }

    /** Cafés see the profile, its offers and its products. */
    public boolean published() {
        return publishedAt != null;
    }
}
