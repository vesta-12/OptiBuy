package kz.optibuy.relationships;

import java.util.Set;
import java.util.UUID;

/**
 * The suppliers a cafe marked (D-35), for the modules above {@code relationships}. It does not check the access of a user:
 * the caller has called {@code OrganizationAccess#require} first. A supplier has one mark, so the sets never overlap.
 */
public interface SupplierMarksLookup {

    /** "My suppliers" of the cafe: ids of suppliers of the catalog. Empty for a cafe that marked none. */
    Set<UUID> mine(UUID organizationId);

    /** The blocked suppliers of the cafe: their offers are hidden from it and never used in a calculation. */
    Set<UUID> blocked(UUID organizationId);
}
