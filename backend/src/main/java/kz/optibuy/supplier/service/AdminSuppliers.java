package kz.optibuy.supplier.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import jakarta.persistence.criteria.Predicate;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import kz.optibuy.shared.api.ApiException;
import kz.optibuy.shared.api.FieldValidationException;
import kz.optibuy.shared.api.PageRequests;
import kz.optibuy.shared.api.VersionCheck;
import kz.optibuy.shared.measure.LocalizedText;
import kz.optibuy.staff.StaffAccess;
import kz.optibuy.staff.StaffJournal;
import kz.optibuy.supplier.SupplierAddress;
import kz.optibuy.supplier.SupplierContact;
import kz.optibuy.supplier.persistence.Supplier;
import kz.optibuy.supplier.persistence.SupplierRepository;
import kz.optibuy.supplier.service.SupplierProfileService.Prepared;
import kz.optibuy.supplier.service.SupplierProfileService.ProfileChanges;

/**
 * The suppliers in the admin panel (D-42, {@code docs/api/12-platform-admin.md}, "Поставщики"): the list, the card, the change of
 * the profile and of the requisites, publishing and hiding. Every method starts with {@link StaffAccess#requireOperator}, and
 * every change writes the journal in the same transaction: the names of the changed fields, never a contact or an address.
 * The contacts, the address and the categories are checked by the same code as in the supplier's own cabinet.
 */
@Service
public class AdminSuppliers {

    static final int MAX_NAME = 200;
    static final int MAX_LEGAL_NAME = 300;
    static final int MAX_QUERY = 200;
    private static final Pattern BIN = Pattern.compile("[0-9]{12}");
    private static final Map<String, String> SORTABLE = Map.of("name", "name", "createdAt", "createdAt", "updatedAt", "updatedAt");

    /** {@code AdminSupplier}. */
    public record AdminSupplier(UUID id, UUID organizationId, String name, String legalName, String bin, LocalizedText description,
            List<SupplierContact> contacts, SupplierAddress address, List<UUID> categoryIds, String verificationStatus,
            Instant publishedAt, boolean isDemo, Instant createdAt, Instant updatedAt, long version) {
    }

    public record SupplierQuery(String text, Boolean published, Boolean demo, UUID organizationId) {
    }

    /**
     * The change. {@code null} is "not sent"; for the texts of the requisites an empty {@code Optional} is "sent as null".
     * {@code profile} carries the description, the categories, the contacts and the address.
     */
    public record SupplierChanges(Optional<String> name, Optional<String> legalName, Optional<String> bin, ProfileChanges profile) {
    }

    private final StaffAccess staff;
    private final StaffJournal journal;
    private final SupplierRepository suppliers;
    private final SupplierProfileService profile;
    private final TransactionTemplate transaction;

    AdminSuppliers(StaffAccess staff, StaffJournal journal, SupplierRepository suppliers, SupplierProfileService profile,
            PlatformTransactionManager transactionManager) {
        this.staff = staff;
        this.journal = journal;
        this.suppliers = suppliers;
        this.profile = profile;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    @Transactional(readOnly = true)
    public Page<AdminSupplier> list(UUID userId, SupplierQuery query, Pageable pageable) {
        staff.requireOperator(userId);
        Pageable page = PageRequests.restrictSort(pageable, SORTABLE, Sort.by("name"));
        String text = query.text() == null || query.text().isBlank() ? null
                : query.text().strip().toLowerCase(Locale.ROOT).replace('ё', 'е');
        if (text != null && text.length() > MAX_QUERY) {
            throw new FieldValidationException("q", "VALIDATION.tooLong");
        }
        Specification<Supplier> filter = (root, q, builder) -> {
            List<Predicate> all = new ArrayList<>();
            if (text != null) {
                String pattern = "%" + text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
                all.add(builder.or(builder.like(builder.lower(root.get("name")), pattern, '\\'),
                        builder.like(builder.lower(builder.coalesce(root.<String>get("legalName"), "")), pattern, '\\'),
                        builder.like(builder.coalesce(root.<String>get("bin"), ""), pattern, '\\')));
            }
            if (query.published() != null) {
                all.add(query.published() ? builder.isNotNull(root.get("publishedAt")) : builder.isNull(root.get("publishedAt")));
            }
            if (query.demo() != null) {
                all.add(builder.equal(root.get("demo"), query.demo()));
            }
            if (query.organizationId() != null) {
                all.add(builder.equal(root.get("organizationId"), query.organizationId()));
            }
            return builder.and(all.toArray(Predicate[]::new));
        };
        return suppliers.findAll(filter, page).map(AdminSuppliers::view);
    }

    /** @throws ApiException 404 for a user who is not staff and for a supplier that does not exist */
    @Transactional(readOnly = true)
    public AdminSupplier get(UUID userId, UUID supplierId) {
        staff.requireOperator(userId);
        return view(suppliers.findById(supplierId).orElseThrow(AdminSuppliers::notFound));
    }

    /**
     * Not one transaction, like the cabinet: the checks and the geocoder come first, then the write.
     *
     * @throws ApiException 404; 409 {@code CONCURRENT_MODIFICATION}
     * @throws FieldValidationException 400
     */
    public AdminSupplier update(UUID userId, UUID supplierId, SupplierChanges changes, Long version) {
        staff.requireOperator(userId);
        if (version == null) {
            throw new FieldValidationException("version", "VALIDATION.required");
        }
        String name = changes.name() == null ? null : requiredName(changes.name().orElse(null));
        String legal = changes.legalName() == null ? null : optional("legalName", changes.legalName().orElse(null), MAX_LEGAL_NAME);
        String bin = changes.bin() == null ? null : checkedBin(changes.bin().orElse(null));
        Prepared prepared = profile.prepare(changes.profile());
        return transaction.execute(status -> {
            Supplier supplier = suppliers.findById(supplierId).orElseThrow(AdminSuppliers::notFound);
            VersionCheck.require(version, supplier.getVersion());
            Map<String, Object> details = new LinkedHashMap<>();
            if (changes.name() != null || changes.legalName() != null || changes.bin() != null) {
                supplier.rename(changes.name() == null ? supplier.getName() : name,
                        changes.legalName() == null ? supplier.getLegalName() : legal,
                        changes.bin() == null ? supplier.getBin() : bin);
                List<String> fields = new ArrayList<>();
                if (changes.name() != null) {
                    fields.add("name");
                }
                if (changes.legalName() != null) {
                    fields.add("legalName");
                }
                if (changes.bin() != null) {
                    fields.add("bin");
                }
                details.put("requisites", fields);
            }
            ProfileChanges own = changes.profile();
            List<String> profileFields = new ArrayList<>();
            if (own.description() != null) {
                profileFields.add("description");
            }
            if (own.categoryIds() != null) {
                profileFields.add("categoryIds");
            }
            if (own.contacts() != null) {
                profileFields.add("contacts");
            }
            if (own.address() != null) {
                profileFields.add("address");
            }
            if (!profileFields.isEmpty()) {
                SupplierProfileService.apply(supplier, own, prepared);
                details.put("profile", profileFields);
            }
            supplier.touch(Instant.now());
            suppliers.saveAndFlush(supplier);
            journal.record(userId, "SUPPLIER_UPDATED", "SUPPLIER", supplier.getId(), supplier.getName(), details);
            return view(supplier);
        });
    }

    /** {@code VERIFIED} and published; a supplier that is published already answers as it is. */
    @Transactional
    public AdminSupplier publish(UUID userId, UUID supplierId) {
        staff.requireOperator(userId);
        Supplier supplier = suppliers.findById(supplierId).orElseThrow(AdminSuppliers::notFound);
        if (supplier.isPublished() && "VERIFIED".equals(supplier.getVerificationStatus())) {
            return view(supplier);
        }
        supplier.publishVerified(Instant.now());
        suppliers.saveAndFlush(supplier);
        journal.record(userId, "SUPPLIER_PUBLISHED", "SUPPLIER", supplier.getId(), supplier.getName(), Map.of("published", true));
        return view(supplier);
    }

    /** Not shown to cafés any more; a supplier that is hidden already answers as it is. */
    @Transactional
    public AdminSupplier hide(UUID userId, UUID supplierId) {
        staff.requireOperator(userId);
        Supplier supplier = suppliers.findById(supplierId).orElseThrow(AdminSuppliers::notFound);
        if (!supplier.isPublished()) {
            return view(supplier);
        }
        supplier.unpublish(Instant.now());
        suppliers.saveAndFlush(supplier);
        journal.record(userId, "SUPPLIER_HIDDEN", "SUPPLIER", supplier.getId(), supplier.getName(), Map.of("published", false));
        return view(supplier);
    }

    private static String requiredName(String value) {
        if (value == null || value.isBlank()) {
            throw new FieldValidationException("name", "VALIDATION.required");
        }
        String text = value.strip();
        if (text.length() > MAX_NAME) {
            throw new FieldValidationException("name", "VALIDATION.tooLong");
        }
        return text;
    }

    private static String optional(String field, String value, int max) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String text = value.strip();
        if (text.length() > max) {
            throw new FieldValidationException(field, "VALIDATION.tooLong");
        }
        return text;
    }

    private static String checkedBin(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String text = value.strip();
        if (!BIN.matcher(text).matches()) {
            throw new FieldValidationException("bin", "VALIDATION.invalid");
        }
        return text;
    }

    private static AdminSupplier view(Supplier supplier) {
        LocalizedText description = supplier.getDescriptionRu() == null || supplier.getDescriptionRu().isBlank() ? null
                : new LocalizedText(supplier.getDescriptionRu(),
                        supplier.getDescriptionKk() == null || supplier.getDescriptionKk().isBlank() ? null : supplier.getDescriptionKk());
        List<SupplierContact> contacts = supplier.getContacts().stream()
                .map(contact -> new SupplierContact(contact.kind(), contact.value(), contact.label(), contact.preferred())).toList();
        return new AdminSupplier(supplier.getId(), supplier.getOrganizationId(), supplier.getName(), supplier.getLegalName(),
                supplier.getBin(), description, contacts, supplier.address(),
                supplier.getCategoryIds().stream().sorted(Comparator.naturalOrder()).toList(),
                supplier.getVerificationStatus(), supplier.getPublishedAt(), supplier.isDemo(), supplier.getCreatedAt(),
                supplier.getUpdatedAt(), supplier.getVersion());
    }

    private static ApiException notFound() {
        return ApiException.notFound("Supplier not found").withMessage("NOT_FOUND.supplier");
    }
}
