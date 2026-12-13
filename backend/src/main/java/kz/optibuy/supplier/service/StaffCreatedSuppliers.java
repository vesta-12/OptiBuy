package kz.optibuy.supplier.service;

import java.time.Instant;
import java.util.UUID;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.identity.OrganizationCreatedByStaff;
import kz.optibuy.identity.OrganizationType;
import kz.optibuy.supplier.OwnSupplier;
import kz.optibuy.supplier.SupplierDirectory;
import kz.optibuy.supplier.persistence.Supplier;
import kz.optibuy.supplier.persistence.SupplierRepository;

/**
 * D-42: a supplier organization that staff made gets its profile at once, {@code VERIFIED} and published: the administrator has
 * done the check. It runs in the transaction that creates the organization, so there is never an organization without a profile
 * that the administrator meant to be shown.
 */
@Component
class StaffCreatedSuppliers {

    private final SupplierDirectory directory;
    private final SupplierRepository suppliers;

    StaffCreatedSuppliers(SupplierDirectory directory, SupplierRepository suppliers) {
        this.directory = directory;
        this.suppliers = suppliers;
    }

    @EventListener
    @Transactional(propagation = Propagation.REQUIRED)
    void on(OrganizationCreatedByStaff event) {
        if (event.type() != OrganizationType.SUPPLIER) {
            return;
        }
        OwnSupplier own = directory.requireOwn(event.organizationId());
        UUID id = own.id();
        Supplier supplier = suppliers.findById(id).orElseThrow();
        supplier.publishVerified(Instant.now());
        suppliers.saveAndFlush(supplier);
    }
}
