package kz.optibuy.supplier.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import kz.optibuy.shared.measure.LocalizedText;
import kz.optibuy.supplier.SupplierContact;
import kz.optibuy.supplier.service.SupplierProfileService.ProfileView;

/**
 * {@code SupplierProfile} of {@code docs/api/06-supplier.md}. {@code logo} is always {@code null} for now: files
 * are not in the MVP week.
 */
public record SupplierProfileResponse(UUID organizationId, LocalizedText description, List<UUID> categoryIds,
        List<SupplierContact> contacts, Object logo, Instant publishedAt, Instant updatedAt, long version) {

    static SupplierProfileResponse of(ProfileView view) {
        return new SupplierProfileResponse(view.organizationId(), view.description(), view.categoryIds(),
                view.contacts(), null, view.publishedAt(), view.updatedAt(), view.version());
    }
}
