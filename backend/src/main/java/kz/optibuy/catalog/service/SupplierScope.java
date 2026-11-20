package kz.optibuy.catalog.service;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Component;

import kz.optibuy.relationships.SupplierMarksLookup;
import kz.optibuy.supplier.SupplierDirectory;

/**
 * The suppliers whose offers a cafe may see in the catalog (D-35): the published ones, without the cafe's black list and,
 * when it asks for "only my suppliers", only those on its "my suppliers" list. One place decides, so the product list, the
 * card, the offers, the suppliers and the similar products agree. The caller has made the access check.
 */
@Component
public class SupplierScope {

    private final SupplierDirectory suppliers;
    private final SupplierMarksLookup marks;

    SupplierScope(SupplierDirectory suppliers, SupplierMarksLookup marks) {
        this.suppliers = suppliers;
        this.marks = marks;
    }

    /** Published suppliers that are not blocked by the cafe; with {@code onlyMine}, only those the cafe marked as its own. */
    public Set<UUID> visible(UUID organizationId, boolean onlyMine) {
        Set<UUID> visible = new HashSet<>(suppliers.publishedIds());
        visible.removeAll(marks.blocked(organizationId));
        if (onlyMine) {
            visible.retainAll(marks.mine(organizationId));
        }
        return Set.copyOf(visible);
    }

    public Set<UUID> blocked(UUID organizationId) {
        return marks.blocked(organizationId);
    }

    public Set<UUID> mine(UUID organizationId) {
        return marks.mine(organizationId);
    }
}
