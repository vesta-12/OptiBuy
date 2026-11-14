package kz.optibuy.contract;

import java.util.Map;

/**
 * KNOWN divergences between the implemented endpoints and the contract fixtures (docs/api/fixtures).
 * <p>
 * The rule (ContractShapeTests): every implemented endpoint is compared with its fixture. A fixture that is NOT
 * listed here must match the real shape, so a new divergence fails CI. A fixture that IS listed here must still
 * differ: when the closing task makes the endpoint match, the test fails until the entry is removed. Each entry
 * names the task that closes it and the reason.
 */
final class ContractDivergences {

    record Divergence(String task, String reason) {
    }

    static final Map<String, Divergence> KNOWN = Map.of(
            "identity/auth-me", new Divergence("B1-02",
                    "Me has 4 fields; the contract adds accountType, emailVerified, locale, phone, phoneVerified, "
                            + "signInMethods, staffRole, version and memberships[].membershipId/permissions/branchScope"),
            "identity/auth-login", new Divergence("B1-02",
                    "login returns the same short Me as /api/auth/me (see identity/auth-me)"),
            "identity/organizations-list", new Divergence("B1-08",
                    "Organization lacks legalName, bin, legalAddress, contactEmail, contactPhone, "
                            + "verificationStatus, myPermissions"),
            "identity/organization", new Divergence("B1-08",
                    "Organization lacks legalName, bin, legalAddress, contactEmail, contactPhone, "
                            + "verificationStatus, myPermissions"),
            "identity/organization-create", new Divergence("B1-08",
                    "Organization lacks legalName, bin, legalAddress, contactEmail, contactPhone, "
                            + "verificationStatus, myPermissions"),
            "identity/organization-update", new Divergence("B1-08",
                    "Organization lacks legalName, bin, legalAddress, contactEmail, contactPhone, "
                            + "verificationStatus, myPermissions"),
            "identity/members-list", new Divergence("B1-10",
                    "Member lacks phone, branchScope, version"),
            "identity/member-add", new Divergence("B1-10",
                    "Member lacks phone, branchScope, version"));

    private ContractDivergences() {
    }
}
