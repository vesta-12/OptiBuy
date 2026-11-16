package kz.optibuy.identity.api;

import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import kz.optibuy.identity.service.BranchService;

/** {@code Omit<Branch, 'id' | 'deliveryZoneName' | 'archived' | 'version'>}; the optional fields may be left out. */
public record CreateBranchRequest(
        @NotBlank @Size(max = 200) String name,
        @NotNull @Valid AddressDto address,
        UUID deliveryZoneId,
        @Size(max = 200) String contactName,
        @Size(max = 32) String contactPhone,
        @Size(max = 1000) String deliveryNotes,
        Boolean isDefault) {

    BranchService.NewBranch toService() {
        return new BranchService.NewBranch(name, address.toService(), deliveryZoneId, contactName, contactPhone,
                deliveryNotes, Boolean.TRUE.equals(isDefault));
    }
}
