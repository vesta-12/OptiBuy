package kz.optibuy.supplier.service;

import static kz.optibuy.identity.Permission.PROFILE_MANAGE;
import static kz.optibuy.identity.Permission.SUPPLIER_DATA_READ;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.reference.CategoryDirectory;
import kz.optibuy.shared.api.FieldValidationException;
import kz.optibuy.shared.api.VersionCheck;
import kz.optibuy.shared.measure.LocalizedText;
import kz.optibuy.supplier.OwnSupplier;
import kz.optibuy.supplier.SupplierContact;
import kz.optibuy.supplier.SupplierDirectory;
import kz.optibuy.supplier.persistence.ContactData;
import kz.optibuy.supplier.persistence.Supplier;
import kz.optibuy.supplier.persistence.SupplierRepository;

/**
 * The profile of a supplier in its cabinet (F-SUP-01, S-03). Every method starts with the access check of
 * {@link SupplierDirectory#authorizeOwn}. Editing the profile never touches the dates of prices and
 * availability: they live with the offers.
 */
@Service
public class SupplierProfileService {

    static final int MAX_CONTACTS = 20;
    static final int MAX_CATEGORIES = 100;
    static final int MAX_DESCRIPTION = 4000;
    static final int MAX_VALUE = 300;
    static final int MAX_LABEL = 100;

    private static final Set<String> CONTACT_KINDS = Set.of("WHATSAPP", "PHONE", "EMAIL", "TELEGRAM", "WEBSITE", "INSTAGRAM");
    private static final Pattern E164 = Pattern.compile("\\+[1-9][0-9]{7,14}");
    private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");
    private static final Pattern HANDLE = Pattern.compile("@[A-Za-z0-9._]{1,64}");

    /** The profile as the cabinet shows it. {@code logo} is not here: files are not in the MVP week. */
    public record ProfileView(UUID organizationId, LocalizedText description, List<UUID> categoryIds,
            List<SupplierContact> contacts, Instant publishedAt, Instant updatedAt, long version) {
    }

    /**
     * What a PATCH changes. {@code null} means "not sent, leave as it is"; for the description an empty
     * {@code Optional} means "sent as null, clear it". {@code logoFileId} is only told about: a logo cannot be set yet.
     */
    public record ProfileChanges(Optional<LocalizedText> description, List<UUID> categoryIds,
            List<SupplierContact> contacts, boolean logoFileIdGiven) {
    }

    private final SupplierDirectory directory;
    private final SupplierRepository suppliers;
    private final CategoryDirectory categories;

    SupplierProfileService(SupplierDirectory directory, SupplierRepository suppliers, CategoryDirectory categories) {
        this.directory = directory;
        this.suppliers = suppliers;
        this.categories = categories;
    }

    /** Made on first use: a supplier that never opened its cabinet gets an empty, unpublished profile. */
    @Transactional
    public ProfileView get(UUID organizationId, UUID userId) {
        OwnSupplier own = directory.authorizeOwn(organizationId, userId, SUPPLIER_DATA_READ);
        return view(suppliers.findById(own.id()).orElseThrow());
    }

    @Transactional
    public ProfileView update(UUID organizationId, UUID userId, ProfileChanges changes, long clientVersion) {
        OwnSupplier own = directory.authorizeOwn(organizationId, userId, PROFILE_MANAGE);
        // a logo is a file of the files module, which is not in the MVP week: temporary, until files exist
        if (changes.logoFileIdGiven()) {
            throw new FieldValidationException("logoFileId", "VALIDATION.logoNotAvailable");
        }
        Set<UUID> categoryIds = changes.categoryIds() == null ? null : checkedCategories(changes.categoryIds());
        List<ContactData> contacts = changes.contacts() == null ? null : checkedContacts(changes.contacts());

        Supplier supplier = suppliers.findById(own.id()).orElseThrow();
        VersionCheck.require(clientVersion, supplier.getVersion());

        if (changes.description() != null) {
            LocalizedText text = changes.description().orElse(null);
            supplier.describe(text == null ? null : text.ru(), text == null ? null : text.kk());
        }
        if (categoryIds != null) {
            supplier.replaceCategories(categoryIds);
        }
        if (contacts != null) {
            supplier.replaceContacts(contacts);
        }
        supplier.touch(Instant.now());
        suppliers.saveAndFlush(supplier);
        return view(supplier);
    }

    private Set<UUID> checkedCategories(List<UUID> ids) {
        if (ids.size() > MAX_CATEGORIES) {
            throw new FieldValidationException("categoryIds", "VALIDATION.tooMany");
        }
        Set<UUID> distinct = new LinkedHashSet<>();
        for (UUID id : ids) {
            if (id == null) {
                throw new FieldValidationException("categoryIds", "VALIDATION.categoryNotAvailable");
            }
            distinct.add(id);
        }
        if (!categories.selectableIds(distinct).containsAll(distinct)) {
            throw new FieldValidationException("categoryIds", "VALIDATION.categoryNotAvailable");
        }
        return distinct;
    }

    private static List<ContactData> checkedContacts(List<SupplierContact> contacts) {
        if (contacts.size() > MAX_CONTACTS) {
            throw new FieldValidationException("contacts", "VALIDATION.tooMany");
        }
        List<ContactData> checked = new ArrayList<>();
        int preferred = 0;
        for (int i = 0; i < contacts.size(); i++) {
            SupplierContact contact = contacts.get(i);
            String path = "contacts[" + i + "]";
            if (contact == null) {
                throw new FieldValidationException(path, "VALIDATION.required");
            }
            if (contact.kind() == null || !CONTACT_KINDS.contains(contact.kind())) {
                throw new FieldValidationException(path + ".kind", "VALIDATION.invalid");
            }
            String value = contact.value() == null ? "" : contact.value().strip();
            if (value.isEmpty()) {
                throw new FieldValidationException(path + ".value", "VALIDATION.required");
            }
            if (value.length() > MAX_VALUE) {
                throw new FieldValidationException(path + ".value", "VALIDATION.tooLong");
            }
            checkValue(path + ".value", contact.kind(), value);
            String label = contact.label() == null || contact.label().isBlank() ? null : contact.label().strip();
            if (label != null && label.length() > MAX_LABEL) {
                throw new FieldValidationException(path + ".label", "VALIDATION.tooLong");
            }
            if (contact.preferred() && ++preferred > 1) {
                throw new FieldValidationException(path + ".preferred", "VALIDATION.preferredOnlyOne");
            }
            checked.add(new ContactData(contact.kind(), value, label, contact.preferred()));
        }
        return checked;
    }

    private static void checkValue(String field, String kind, String value) {
        switch (kind) {
            case "PHONE", "WHATSAPP" -> {
                if (!E164.matcher(value).matches()) {
                    throw new FieldValidationException(field, "VALIDATION.contactPhone");
                }
            }
            case "EMAIL" -> {
                if (!EMAIL.matcher(value).matches()) {
                    throw new FieldValidationException(field, "VALIDATION.contactEmail");
                }
            }
            case "TELEGRAM", "INSTAGRAM" -> {
                if (!HANDLE.matcher(value).matches() && !isWebLink(value)) {
                    throw new FieldValidationException(field, "VALIDATION.contactLink");
                }
            }
            default -> {
                // WEBSITE: shown as a link, so a javascript: or data: value must not get as far as a page
                if (!isWebLink(value)) {
                    throw new FieldValidationException(field, "VALIDATION.contactLink");
                }
            }
        }
    }

    private static boolean isWebLink(String value) {
        try {
            URI uri = new URI(value);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            return (scheme.equals("http") || scheme.equals("https")) && uri.getRawAuthority() != null
                    && !uri.getRawAuthority().contains("@");
        } catch (URISyntaxException e) {
            return false;
        }
    }

    private static ProfileView view(Supplier supplier) {
        LocalizedText description = supplier.getDescriptionRu() == null || supplier.getDescriptionRu().isBlank() ? null
                : new LocalizedText(supplier.getDescriptionRu(),
                        supplier.getDescriptionKk() == null || supplier.getDescriptionKk().isBlank() ? null : supplier.getDescriptionKk());
        List<SupplierContact> contacts = supplier.getContacts().stream()
                .map(contact -> new SupplierContact(contact.kind(), contact.value(), contact.label(), contact.preferred()))
                .toList();
        List<UUID> categoryIds = supplier.getCategoryIds().stream().sorted(Comparator.naturalOrder()).toList();
        return new ProfileView(supplier.getOrganizationId(), description, categoryIds, contacts,
                supplier.getPublishedAt(), supplier.getUpdatedAt(), supplier.getVersion());
    }
}
