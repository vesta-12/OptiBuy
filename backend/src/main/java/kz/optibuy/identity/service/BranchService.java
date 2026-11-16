package kz.optibuy.identity.service;

import static kz.optibuy.identity.Permission.BRANCHES_MANAGE;
import static kz.optibuy.identity.Permission.ORGANIZATION_READ;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.identity.OrganizationAccess;
import kz.optibuy.identity.OrganizationType;
import kz.optibuy.identity.persistence.Branch;
import kz.optibuy.identity.persistence.BranchRepository;
import kz.optibuy.identity.persistence.City;
import kz.optibuy.identity.persistence.Organization;
import kz.optibuy.identity.persistence.OrganizationRepository;
import kz.optibuy.reference.DeliveryZoneDirectory;
import kz.optibuy.reference.DeliveryZoneRef;
import kz.optibuy.shared.api.ApiException;
import kz.optibuy.shared.api.FieldValidationException;
import kz.optibuy.shared.api.VersionCheck;

/**
 * Branches of a café (G-12). Every method starts with the access check; a branch is looked up by its id and
 * the organization id. Changes take a row lock on the organization first, so that "one default branch" is
 * decided against a state nobody else is changing, and the unique index stays a last resort, not a flow.
 */
@Service
public class BranchService {

    public static final String BRANCH_ARCHIVED = "BRANCH_ARCHIVED";
    public static final String BRANCH_IS_DEFAULT = "BRANCH_IS_DEFAULT";

    private static final int COORDINATE_SCALE = 6;
    private static final BigDecimal MAX_LATITUDE = BigDecimal.valueOf(90);
    private static final BigDecimal MAX_LONGITUDE = BigDecimal.valueOf(180);

    /** The address of a branch. {@code latitude} and {@code longitude} are both set or both {@code null}. */
    public record Address(City city, String street, String building, String unit, String comment,
            BigDecimal latitude, BigDecimal longitude) {
    }

    /** A new branch. {@code makeDefault} asks for the default flag; the first branch gets it anyway. */
    public record NewBranch(String name, Address address, UUID deliveryZoneId, String contactName,
            String contactPhone, String deliveryNotes, boolean makeDefault) {
    }

    /**
     * What a PATCH changes. {@code null} means "not sent, leave as it is"; for the {@code Optional} fields an
     * empty one means "sent as null, clear it". The address is replaced as a whole.
     */
    public record BranchChanges(String name, Address address, Optional<UUID> deliveryZoneId,
            Optional<String> contactName, Optional<String> contactPhone, Optional<String> deliveryNotes,
            Boolean makeDefault) {
    }

    /** A branch with its zone, whose name the caller shows in the language of the request. */
    public record BranchView(Branch branch, DeliveryZoneRef zone) {
    }

    private final BranchRepository branches;
    private final OrganizationRepository organizations;
    private final OrganizationAccess access;
    private final DeliveryZoneDirectory zones;

    BranchService(BranchRepository branches, OrganizationRepository organizations, OrganizationAccess access,
            DeliveryZoneDirectory zones) {
        this.branches = branches;
        this.organizations = organizations;
        this.access = access;
        this.zones = zones;
    }

    @Transactional(readOnly = true)
    public List<BranchView> list(UUID organizationId, UUID userId, boolean archived) {
        access.require(organizationId, userId, ORGANIZATION_READ);
        requireCafe(organizations.findById(organizationId).orElseThrow(BranchService::branchesNotFound));
        return branches.findTop100ByOrganizationIdAndArchivedOrderByDefaultBranchDescNameAscIdAsc(organizationId, archived)
                .stream().map(this::view).toList();
    }

    @Transactional
    public BranchView create(UUID organizationId, UUID userId, NewBranch draft) {
        access.require(organizationId, userId, BRANCHES_MANAGE);
        String name = requiredText("name", draft.name());
        Address address = checkedAddress(draft.address());
        lockCafe(organizationId);
        requireSelectableZone(draft.deliveryZoneId());

        Branch branch = new Branch(organizationId, name);
        applyAddress(branch, address);
        branch.assignDeliveryZone(draft.deliveryZoneId());
        branch.changeContact(optionalText(draft.contactName()), optionalText(draft.contactPhone()),
                optionalText(draft.deliveryNotes()));
        Optional<Branch> currentDefault = branches.findByOrganizationIdAndDefaultBranchTrue(organizationId);
        if (draft.makeDefault() || currentDefault.isEmpty()) {
            demote(currentDefault);
            branch.makeDefault();
        }
        return view(branches.saveAndFlush(branch));
    }

    /** {@code clientVersion} is the version the user saw. */
    @Transactional
    public BranchView update(UUID organizationId, UUID userId, UUID branchId, BranchChanges changes,
            long clientVersion) {
        access.require(organizationId, userId, BRANCHES_MANAGE);
        if (Boolean.FALSE.equals(changes.makeDefault())) {
            // the flag moves only by making another branch the default one
            throw new FieldValidationException("isDefault", "VALIDATION.defaultCannotBeCleared");
        }
        String name = changes.name() == null ? null : requiredText("name", changes.name());
        Address address = changes.address() == null ? null : checkedAddress(changes.address());
        lockCafe(organizationId);
        Branch branch = ownBranch(organizationId, branchId);
        if (branch.isArchived()) {
            throw archived();
        }
        VersionCheck.require(clientVersion, branch.getVersion());

        if (name != null) {
            branch.rename(name);
        }
        if (address != null) {
            applyAddress(branch, address);
        }
        if (changes.deliveryZoneId() != null) {
            UUID zoneId = changes.deliveryZoneId().orElse(null);
            if (zoneId != null && !zoneId.equals(branch.getDeliveryZoneId())) {
                requireSelectableZone(zoneId);
            }
            branch.assignDeliveryZone(zoneId);
        }
        branch.changeContact(
                changes.contactName() == null ? branch.getContactName() : optionalText(changes.contactName().orElse(null)),
                changes.contactPhone() == null ? branch.getContactPhone() : optionalText(changes.contactPhone().orElse(null)),
                changes.deliveryNotes() == null ? branch.getDeliveryNotes() : optionalText(changes.deliveryNotes().orElse(null)));
        if (Boolean.TRUE.equals(changes.makeDefault()) && !branch.isDefaultBranch()) {
            demote(branches.findByOrganizationIdAndDefaultBranchTrue(organizationId));
            branch.makeDefault();
        }
        return view(branches.saveAndFlush(branch));
    }

    /**
     * The default branch stays while there are other active ones: it has to hand the flag over first. The last
     * active branch may go, and then there is no default one until a branch is restored or created.
     */
    @Transactional
    public BranchView archive(UUID organizationId, UUID userId, UUID branchId) {
        access.require(organizationId, userId, BRANCHES_MANAGE);
        lockCafe(organizationId);
        Branch branch = ownBranch(organizationId, branchId);
        if (branch.isArchived()) {
            return view(branch);
        }
        if (branch.isDefaultBranch()
                && branches.existsByOrganizationIdAndArchivedFalseAndIdNot(organizationId, branch.getId())) {
            throw ApiException.conflict(BRANCH_IS_DEFAULT, "The default branch cannot be archived while others are active");
        }
        branch.archive();
        return view(branches.saveAndFlush(branch));
    }

    /** The restored branch becomes the default one if there is none. */
    @Transactional
    public BranchView restore(UUID organizationId, UUID userId, UUID branchId) {
        access.require(organizationId, userId, BRANCHES_MANAGE);
        lockCafe(organizationId);
        Branch branch = ownBranch(organizationId, branchId);
        if (!branch.isArchived()) {
            return view(branch);
        }
        branch.restore();
        if (branches.findByOrganizationIdAndDefaultBranchTrue(organizationId).isEmpty()) {
            branch.makeDefault();
        }
        return view(branches.saveAndFlush(branch));
    }

    private void lockCafe(UUID organizationId) {
        requireCafe(organizations.findByIdForUpdate(organizationId).orElseThrow(BranchService::branchesNotFound));
    }

    /** Suppliers have no branches. The answer is the one for an object that is not there. */
    private static void requireCafe(Organization organization) {
        if (organization.getType() != OrganizationType.CAFE) {
            throw branchesNotFound();
        }
    }

    private Branch ownBranch(UUID organizationId, UUID branchId) {
        return branches.findByIdAndOrganizationId(branchId, organizationId)
                .orElseThrow(() -> ApiException.notFound("Branch not found").withMessage("NOT_FOUND.branch"));
    }

    /** The old default branch loses the flag before the new one gets it: the unique index checks every statement. */
    private void demote(Optional<Branch> currentDefault) {
        currentDefault.ifPresent(old -> {
            old.clearDefault();
            branches.saveAndFlush(old);
        });
    }

    private void requireSelectableZone(UUID zoneId) {
        if (zoneId != null && zones.findSelectable(zoneId).isEmpty()) {
            throw new FieldValidationException("deliveryZoneId", "VALIDATION.zoneNotAvailable");
        }
    }

    private BranchView view(Branch branch) {
        UUID zoneId = branch.getDeliveryZoneId();
        return new BranchView(branch, zoneId == null ? null : zones.find(zoneId).orElse(null));
    }

    private static void applyAddress(Branch branch, Address address) {
        branch.changeAddress(address.city(), address.street(), address.building(), address.unit(), address.comment(),
                address.latitude(), address.longitude());
    }

    /** Trimmed texts, a blank optional one is {@code null}, the coordinates in range and to the column's scale. */
    private static Address checkedAddress(Address address) {
        BigDecimal latitude = address.latitude();
        BigDecimal longitude = address.longitude();
        if ((latitude == null) != (longitude == null)
                || latitude != null && (latitude.abs().compareTo(MAX_LATITUDE) > 0
                        || longitude.abs().compareTo(MAX_LONGITUDE) > 0)) {
            throw new FieldValidationException("address.location", "VALIDATION.locationOutOfRange");
        }
        return new Address(address.city(), requiredText("address.street", address.street()),
                requiredText("address.building", address.building()), optionalText(address.unit()),
                optionalText(address.comment()),
                latitude == null ? null : latitude.setScale(COORDINATE_SCALE, RoundingMode.HALF_UP),
                longitude == null ? null : longitude.setScale(COORDINATE_SCALE, RoundingMode.HALF_UP));
    }

    private static String requiredText(String field, String value) {
        if (value == null || value.isBlank()) {
            throw new FieldValidationException(field, "NotBlank");
        }
        return value.strip();
    }

    private static String optionalText(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static ApiException archived() {
        return ApiException.conflict(BRANCH_ARCHIVED, "An archived branch cannot be changed");
    }

    private static ApiException branchesNotFound() {
        return ApiException.notFound("Only a cafe has branches").withMessage("NOT_FOUND.branches");
    }
}
