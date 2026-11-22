package kz.optibuy.supplier.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import kz.optibuy.shared.measure.LocalizedText;
import kz.optibuy.supplier.SupplierAddress;
import kz.optibuy.supplier.SupplierContact;
import kz.optibuy.supplier.service.SupplierProfileService.ProfileView;

/**
 * {@code SupplierProfile} of {@code docs/api/06-supplier.md}. {@code logo} is always {@code null} for now: files
 * are not in the MVP week.
 */
public record SupplierProfileResponse(UUID organizationId, LocalizedText description, List<UUID> categoryIds,
        List<SupplierContact> contacts, AddressResponse address, Object logo, Instant publishedAt, Instant updatedAt, long version) {

    /** {@code Address} of {@code docs/api/01-identity.md}: the same shape as the address of a branch. */
    public record AddressResponse(String city, String street, String building, String unit, String comment, Location location) {

        public record Location(BigDecimal lat, BigDecimal lng) {
        }

        static AddressResponse of(SupplierAddress address) {
            return address == null ? null : new AddressResponse(address.city(), address.street(), address.building(),
                    address.unit(), address.comment(), address.located() ? new Location(address.lat(), address.lng()) : null);
        }
    }

    static SupplierProfileResponse of(ProfileView view) {
        return new SupplierProfileResponse(view.organizationId(), view.description(), view.categoryIds(),
                view.contacts(), AddressResponse.of(view.address()), null, view.publishedAt(), view.updatedAt(), view.version());
    }
}
