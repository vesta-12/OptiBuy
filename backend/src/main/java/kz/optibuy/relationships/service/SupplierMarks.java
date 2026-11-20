package kz.optibuy.relationships.service;

import static kz.optibuy.identity.Permission.PURCHASES_EDIT;
import static kz.optibuy.identity.Permission.PURCHASES_READ;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.identity.CafeBranches;
import kz.optibuy.identity.OrganizationAccess;
import kz.optibuy.relationships.persistence.SupplierMarkStore;
import kz.optibuy.shared.api.ApiException;
import kz.optibuy.supplier.SupplierDirectory;

/**
 * "My suppliers" and the black list of a cafe (D-35; F-REL-01). Only the cafe itself reads and changes its marks; the
 * supplier never learns of them. Only a published supplier of the catalog can be marked: any other is "not found".
 */
@Service
public class SupplierMarks {

    /** {@code SupplierMarks} of {@code docs/api/05-relationships.md}. */
    public record Marks(List<UUID> mine, List<UUID> blocked) {
    }

    public enum Mark { MINE, BLOCKED }

    private final OrganizationAccess access;
    private final CafeBranches cafes;
    private final SupplierDirectory suppliers;
    private final SupplierMarkStore store;

    SupplierMarks(OrganizationAccess access, CafeBranches cafes, SupplierDirectory suppliers, SupplierMarkStore store) {
        this.access = access;
        this.cafes = cafes;
        this.suppliers = suppliers;
        this.store = store;
    }

    /** @throws ApiException 404 for an organization that is not the user's or not a cafe; 403 without the permission */
    @Transactional(readOnly = true)
    public Marks list(UUID organizationId, UUID userId) {
        access.require(organizationId, userId, PURCHASES_READ);
        cafes.requireCafe(organizationId);
        return read(organizationId);
    }

    /** @throws ApiException 404 for a supplier that is missing or whose profile is not published */
    @Transactional
    public Marks put(UUID organizationId, UUID userId, UUID supplierId, Mark mark) {
        access.require(organizationId, userId, PURCHASES_EDIT);
        cafes.requireCafe(organizationId);
        requirePublished(supplierId);
        store.put(organizationId, supplierId, mark.name(), userId, Instant.now());
        return read(organizationId);
    }

    /** Removing a mark that is not there is not an error; an unknown supplier is still 404. */
    @Transactional
    public Marks remove(UUID organizationId, UUID userId, UUID supplierId) {
        access.require(organizationId, userId, PURCHASES_EDIT);
        cafes.requireCafe(organizationId);
        requirePublished(supplierId);
        store.remove(organizationId, supplierId);
        return read(organizationId);
    }

    private Marks read(UUID organizationId) {
        return new Marks(List.copyOf(store.mine(organizationId)), List.copyOf(store.blocked(organizationId)));
    }

    private void requirePublished(UUID supplierId) {
        if (!suppliers.publishedIds().contains(supplierId)) {
            throw ApiException.notFound("Supplier not found").withMessage("NOT_FOUND.supplier");
        }
    }
}
