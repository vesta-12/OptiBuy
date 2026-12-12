package kz.optibuy.identity;

import java.util.UUID;

/**
 * An organization that platform staff made for an account (D-42). Published inside the transaction that creates it, so that the
 * modules that keep data per organization can make theirs in the same transaction: {@code supplier} makes the profile of a
 * supplier, already verified and published, because the check was done by the administrator.
 *
 * @param actorId the staff member
 */
public record OrganizationCreatedByStaff(UUID organizationId, OrganizationType type, String name, UUID actorId) {
}
