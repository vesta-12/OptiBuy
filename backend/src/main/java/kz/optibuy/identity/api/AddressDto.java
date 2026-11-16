package kz.optibuy.identity.api;

import java.math.BigDecimal;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import kz.optibuy.identity.persistence.Branch;
import kz.optibuy.identity.persistence.City;
import kz.optibuy.identity.service.BranchService;

/** The address of a branch, as in the contract ({@code Address}). */
public record AddressDto(
        @NotNull City city,
        @NotBlank @Size(max = 200) String street,
        @NotBlank @Size(max = 50) String building,
        @Size(max = 50) String unit,
        @Size(max = 500) String comment,
        @Valid LocationDto location) {

    /** Both coordinates or none: a half of a point is not a location. */
    public record LocationDto(@NotNull BigDecimal lat, @NotNull BigDecimal lng) {
    }

    static AddressDto of(Branch branch) {
        LocationDto location = branch.getLatitude() == null ? null
                : new LocationDto(branch.getLatitude(), branch.getLongitude());
        return new AddressDto(branch.getCity(), branch.getStreet(), branch.getBuilding(), branch.getUnit(),
                branch.getAddressComment(), location);
    }

    BranchService.Address toService() {
        return new BranchService.Address(city, street, building, unit, comment,
                location == null ? null : location.lat(), location == null ? null : location.lng());
    }
}
