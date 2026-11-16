package kz.optibuy.identity.api;

import java.util.Locale;
import java.util.UUID;

import kz.optibuy.identity.persistence.Branch;
import kz.optibuy.identity.service.BranchService.BranchView;

/** A branch as in the contract ({@code Branch}); the name of the zone is in the language of the request. */
public record BranchResponse(UUID id, String name, AddressDto address, UUID deliveryZoneId, String deliveryZoneName,
        String contactName, String contactPhone, String deliveryNotes, boolean isDefault, boolean archived,
        long version) {

    static BranchResponse of(BranchView view, Locale language) {
        Branch branch = view.branch();
        return new BranchResponse(branch.getId(), branch.getName(), AddressDto.of(branch), branch.getDeliveryZoneId(),
                view.zone() == null ? null : view.zone().name(language), branch.getContactName(),
                branch.getContactPhone(), branch.getDeliveryNotes(), branch.isDefaultBranch(), branch.isArchived(),
                branch.getVersion());
    }
}
