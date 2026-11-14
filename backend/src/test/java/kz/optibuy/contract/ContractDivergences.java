package kz.optibuy.contract;

import java.util.Arrays;
import java.util.Map;
import java.util.Set;

/**
 * KNOWN divergences between the implemented endpoints and the contract fixtures (docs/api/fixtures).
 * <p>
 * The rule (ContractShapeTests): every implemented endpoint is compared with its fixture. A fixture that is NOT
 * listed here must match the real shape, so a new divergence fails CI. A fixture that IS listed here is PINNED:
 * the real response must have exactly the pinned {@code differences} (the strings {@link JsonShape} produces, array
 * indexes written as {@code []}) and, if given, the pinned {@code status}. A difference outside the pinned set (a
 * renamed field, a new extra field) fails, and so does a pinned difference that disappeared: the closing task made
 * progress, so shrink the entry (remove it when nothing is left). Each entry names the task that closes it and the
 * reason.
 */
final class ContractDivergences {

    /**
     * @param status the status the code really returns when it differs from the contract's, else {@code null}
     * @param differences the exact {@link JsonShape} differences of the real body from the fixture body
     */
    record Divergence(String task, String reason, Integer status, Set<String> differences) {
    }

    private static Divergence shape(String task, String reason, String... differences) {
        return new Divergence(task, reason, null, Set.of(differences));
    }

    private static final String ME_REASON = "Me has 4 fields; the contract adds accountType, emailVerified, locale, "
            + "phone, phoneVerified, signInMethods, staffRole, version and memberships[].membershipId/permissions/"
            + "branchScope";

    private static final String[] ME_DIFFERENCES = {
        "$.accountType: missing", "$.emailVerified: missing", "$.locale: missing", "$.phone: missing",
        "$.phoneVerified: missing", "$.signInMethods: missing", "$.staffRole: missing", "$.version: missing",
        "$.memberships[].membershipId: missing", "$.memberships[].permissions: missing",
        "$.memberships[].branchScope: missing"};

    private static final String ORGANIZATION_REASON = "Organization lacks legalName, bin, legalAddress, "
            + "contactEmail, contactPhone, verificationStatus, myPermissions";

    private static final String[] ORGANIZATION_FIELDS = {
        "legalName", "bin", "legalAddress", "contactEmail", "contactPhone", "verificationStatus", "myPermissions"};

    private static final String MEMBER_REASON = "Member lacks phone, branchScope, version";

    static final Map<String, Divergence> KNOWN = Map.ofEntries(
            Map.entry("identity/auth-me", shape("B1-02", ME_REASON, ME_DIFFERENCES)),
            Map.entry("identity/auth-login", shape("B1-02",
                    "login returns the same short Me as /api/auth/me (see identity/auth-me)", ME_DIFFERENCES)),
            Map.entry("identity/organizations-list", shape("B1-08", ORGANIZATION_REASON,
                    missing("$.items[].", ORGANIZATION_FIELDS))),
            Map.entry("identity/organization", shape("B1-08", ORGANIZATION_REASON,
                    missing("$.", ORGANIZATION_FIELDS))),
            Map.entry("identity/organization-create", shape("B1-08", ORGANIZATION_REASON,
                    missing("$.", ORGANIZATION_FIELDS))),
            Map.entry("identity/organization-update", shape("B1-08", ORGANIZATION_REASON,
                    missing("$.", ORGANIZATION_FIELDS))),
            Map.entry("identity/members-list", shape("B1-10", MEMBER_REASON,
                    missing("$.items[].", "phone", "branchScope", "version"))),
            // the contract row has no response, so the fixture says 200; the code answers 201 (RouteRegistry too)
            Map.entry("identity/member-add", new Divergence("B1-10",
                    "STATUS 201 instead of the contract's default 200 (01-identity.md:242 names no response); "
                            + MEMBER_REASON,
                    201, Set.of(missing("$.", "phone", "branchScope", "version")))),
            // the contract: `POST /api/auth/register` -> `202` without a body; the code answers 201 with the user
            Map.entry("identity/auth-register", new Divergence("B1-02",
                    "STATUS 201 with the new user in the body instead of 202 without a body", 201,
                    Set.of("$: the contract has no body, got an object"))));

    /** {@code prefix + field + ": missing"} for each field. */
    private static String[] missing(String prefix, String... fields) {
        return Arrays.stream(fields).map(field -> prefix + field + ": missing").toArray(String[]::new);
    }

    private ContractDivergences() {
    }
}
