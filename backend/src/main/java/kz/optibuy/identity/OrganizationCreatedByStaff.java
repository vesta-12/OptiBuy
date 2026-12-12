package kz.optibuy.identity;

import java.util.UUID;

/**
 * Published, synchronously and inside the transaction, when staff creates an organization for a client (D-42: the approval of
 * an application, a new account of a café or a supplier). A listener of another module may react in the same transaction;
 * the supplier module makes the profile of a supplier organization verified and published, because the check was done by staff.
 *
 * @param organizationId the new organization
 * @param type its side of the marketplace
 * @param name its name
 * @param actorId the staff member who made it
 */
public record OrganizationCreatedByStaff(UUID organizationId, OrganizationType type, String name, UUID actorId) {
}
