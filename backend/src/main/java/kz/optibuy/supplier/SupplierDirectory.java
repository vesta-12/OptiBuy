package kz.optibuy.supplier;

import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.identity.OrganizationAccess;
import kz.optibuy.identity.Permission;
import kz.optibuy.identity.SupplierOrganizations;
import kz.optibuy.shared.measure.DataSource;
import kz.optibuy.shared.measure.LocalizedText;
import kz.optibuy.staff.PlatformSettings;
import kz.optibuy.supplier.persistence.Supplier;
import kz.optibuy.supplier.persistence.SupplierRepository;

/** The supplier profiles for the modules above {@code supplier}; what the supplier edits itself is in the cabinet. */
@Service
public class SupplierDirectory {

    private final SupplierRepository suppliers;
    private final SupplierOrganizations organizations;
    private final OrganizationAccess access;
    private final PlatformSettings settings;

    SupplierDirectory(SupplierRepository suppliers, SupplierOrganizations organizations, OrganizationAccess access,
            PlatformSettings settings) {
        this.suppliers = suppliers;
        this.organizations = organizations;
        this.access = access;
        this.settings = settings;
    }

    /**
     * The suppliers whose profile is published ({@code D-07}): only their offers and the products they created
     * are shown to cafés. The set is small for the pilot, so it is returned whole. D-42: when the administrator has switched
     * the test data off ({@code showDemoData = false}), a test supplier is not in it.
     */
    @Transactional(readOnly = true)
    public Set<UUID> publishedIds() {
        return Set.copyOf(settings.showDemoData() ? suppliers.findPublishedIds() : suppliers.findPublishedRealIds());
    }

    /** The profile that a café may open: published and, with the test data switched off, not a test one (D-42). */
    @Transactional(readOnly = true)
    public Optional<SupplierCard> findVisibleToCafes(UUID supplierId) {
        return suppliers.findById(supplierId).filter(Supplier::isPublished)
                .filter(supplier -> !supplier.isDemo() || settings.showDemoData()).map(SupplierDirectory::toCard);
    }

    /** A profile, published or not: the caller decides what a café may see ({@link SupplierCard#published()}). */
    @Transactional(readOnly = true)
    public Optional<SupplierCard> find(UUID supplierId) {
        return suppliers.findById(supplierId).map(SupplierDirectory::toCard);
    }

    /** The profiles that exist, by id. An id without a profile is not in the map. */
    @Transactional(readOnly = true)
    public Map<UUID, SupplierCard> findAll(Collection<UUID> supplierIds) {
        Map<UUID, SupplierCard> found = new LinkedHashMap<>();
        if (!supplierIds.isEmpty()) {
            suppliers.findAllById(supplierIds).forEach(supplier -> found.put(supplier.getId(), toCard(supplier)));
        }
        return found;
    }

    /** All published profiles, by name. Small for the pilot, so it is returned whole. */
    @Transactional(readOnly = true)
    public List<SupplierCard> published() {
        return (settings.showDemoData() ? suppliers.findByPublishedAtIsNotNullOrderByNameAscIdAsc()
                : suppliers.findByPublishedAtIsNotNullAndDemoFalseOrderByNameAscIdAsc()).stream().map(SupplierDirectory::toCard).toList();
    }

    /**
     * The profile of a supplier organization, made on first use: the name of the organization, source
     * {@code SUPPLIER}, {@code UNVERIFIED}, not published. It does not check the access of a user, see
     * {@link #authorizeOwn}.
     *
     * @throws kz.optibuy.shared.api.ApiException 404 {@code NOT_FOUND} if the organization is not a supplier
     */
    @Transactional
    public OwnSupplier requireOwn(UUID supplierOrganizationId) {
        String name = organizations.requireSupplier(supplierOrganizationId);
        suppliers.insertManaged(UUID.randomUUID(), supplierOrganizationId, name, Instant.now());
        Supplier supplier = suppliers.findByOrganizationId(supplierOrganizationId).orElseThrow();
        return new OwnSupplier(supplier.getId(), "VERIFIED".equals(supplier.getVerificationStatus()), supplier.isPublished());
    }

    /**
     * The door of every supplier cabinet endpoint: the user is a member of the organization (404 if not), the
     * organization is a supplier (404 if not, whatever the role: a café owner must not learn anything), and the
     * role grants the permission (403 if not). Only then is the profile made or read.
     */
    @Transactional
    public OwnSupplier authorizeOwn(UUID supplierOrganizationId, UUID userId, Permission permission) {
        access.require(supplierOrganizationId, userId, Permission.ORGANIZATION_READ);
        organizations.requireSupplier(supplierOrganizationId);
        access.require(supplierOrganizationId, userId, permission);
        return requireOwn(supplierOrganizationId);
    }

    private static SupplierCard toCard(Supplier supplier) {
        String kazakh = blankToNull(supplier.getDescriptionKk());
        LocalizedText description = blankToNull(supplier.getDescriptionRu()) == null ? null
                : new LocalizedText(supplier.getDescriptionRu(), kazakh);
        List<SupplierContact> contacts = supplier.getContacts().stream()
                .map(contact -> new SupplierContact(contact.kind(), contact.value(), contact.label(), contact.preferred()))
                .toList();
        List<UUID> categoryIds = supplier.getCategoryIds().stream().sorted(Comparator.naturalOrder()).toList();
        DataSource source = new DataSource(DataSource.Kind.valueOf(supplier.getSourceKind()),
                blankToNull(supplier.getSourceLabel()), blankToNull(supplier.getSourceUrl()));
        return new SupplierCard(supplier.getId(), supplier.getOrganizationId(), supplier.getName(),
                supplier.getLegalName(), supplier.getBin(), description, contacts, categoryIds,
                supplier.getVerificationStatus(), supplier.getPublishedAt(), source, supplier.isDemo(),
                supplier.getUpdatedAt(), supplier.address());
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text;
    }
}
