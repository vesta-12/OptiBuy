package kz.optibuy.supplier;

import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kz.optibuy.supplier.persistence.SupplierRepository;

/** Read-only view of the supplier profiles for the modules above {@code supplier}. */
@Service
public class SupplierDirectory {

    private final SupplierRepository suppliers;

    SupplierDirectory(SupplierRepository suppliers) {
        this.suppliers = suppliers;
    }

    /**
     * The suppliers whose profile is published ({@code D-07}): only their offers and the products they created
     * are shown to cafés. The set is small for the pilot, so it is returned whole.
     */
    @Transactional(readOnly = true)
    public Set<UUID> publishedIds() {
        return Set.copyOf(suppliers.findPublishedIds());
    }
}
