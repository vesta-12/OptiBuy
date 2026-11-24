package kz.optibuy.routes;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Function;

import org.springframework.http.HttpMethod;

import kz.optibuy.identity.Permission;

/**
 * What one route promises and a request to test it with.
 *
 * @param success the exact status of the positive control
 * @param request a fully valid request against the objects of a {@link RouteWorld}
 * @param filterRoute handled by a security filter, so it is not in {@code RequestMappingHandlerMapping}
 * @param branchScoped limited by {@code branchScope}. Nothing has it before {@code B1-09}, and until the check
 *        for it is written such a route does not pass.
 * @param notVersioned a {@code PATCH} or {@code PUT} that takes no version. The contract asks for one on every
 *        such route, so this is an exception somebody has to justify.
 * @param sharedObjects path variables that belong to no organization, like a product of the common catalog, so
 *        that another organization reaching them is right
 * @param versionField the name of the version in the body: the contract also has {@code cartVersion}
 * @param keyed the route takes an {@code Idempotency-Key} (B0-07): every request of a check carries a new one, so that a
 *        refusal after a success is not taken for a replay
 */
public record RouteEntry(HttpMethod method, String template, RouteAccess access, Permission permission, int success,
        Function<RouteWorld, RouteRequest> request, boolean filterRoute, boolean branchScoped, boolean notVersioned,
        Set<String> sharedObjects, String versionField, boolean keyed) {

    public RouteEntry(HttpMethod method, String template, RouteAccess access, Permission permission, int success,
            Function<RouteWorld, RouteRequest> request, boolean filterRoute, boolean branchScoped, boolean notVersioned,
            Set<String> sharedObjects, String versionField) {
        this(method, template, access, permission, success, request, filterRoute, branchScoped, notVersioned, sharedObjects,
                versionField, false);
    }

    /**
     * How the organization is named in a path: {@code organizationId} in the code, the others as the contracts
     * write them (01, 03, 06). Anything else is a nested object.
     */
    static final String SHARED_LIST = "items";

    /** D-33: marker of a POST that reads only (the checkout preview): the checks treat it like a read, CSRF aside. */
    static final String READ_ONLY_POST = "readOnlyPost";

    /** D-40: marker of a write that every member may do, because it records only the member's own use (the activity of a cafe). */
    static final String OWN_USAGE = "ownUsage";

    static final Set<String> ORGANIZATION_VARIABLES = Set.of("organizationId", "orgId", "cafeOrgId", "supplierOrgId");

    public static RouteEntry publicRoute(HttpMethod method, String template, int success, Function<RouteWorld, RouteRequest> request) {
        return new RouteEntry(method, template, RouteAccess.PUBLIC, null, success, request, false, false, false, Set.of(), "version", false);
    }

    public static RouteEntry authenticated(HttpMethod method, String template, int success, Function<RouteWorld, RouteRequest> request) {
        return new RouteEntry(method, template, RouteAccess.AUTHENTICATED, null, success, request, false, false, false, Set.of(), "version", false);
    }

    public static RouteEntry organization(HttpMethod method, String template, Permission permission, int success,
            Function<RouteWorld, RouteRequest> request) {
        return new RouteEntry(method, template, RouteAccess.ORGANIZATION, permission, success, request, false, false, false, Set.of(), "version", false);
    }

    public static RouteEntry staff(HttpMethod method, String template, int success, Function<RouteWorld, RouteRequest> request) {
        return new RouteEntry(method, template, RouteAccess.STAFF, null, success, request, false, false, false, Set.of(), "version", false);
    }

    public RouteEntry handledByFilter() {
        return new RouteEntry(method, template, access, permission, success, request, true, branchScoped, notVersioned, sharedObjects, versionField, keyed);
    }

    public RouteEntry limitedByBranchScope() {
        return new RouteEntry(method, template, access, permission, success, request, filterRoute, true, notVersioned, sharedObjects, versionField, keyed);
    }

    /** @param why goes into the source so that a reviewer can judge it */
    public RouteEntry withoutVersion(String why) {
        if (why == null || why.isBlank()) {
            throw new IllegalArgumentException(this + ": say why this route has no version");
        }
        return new RouteEntry(method, template, access, permission, success, request, filterRoute, branchScoped, true, sharedObjects, versionField, keyed);
    }

    public RouteEntry withVersionField(String field) {
        return new RouteEntry(method, template, access, permission, success, request, filterRoute, branchScoped, notVersioned, sharedObjects, field, keyed);
    }

    public RouteEntry sharedObject(String variable) {
        Set<String> shared = new HashSet<>(sharedObjects);
        shared.add(variable);
        return new RouteEntry(method, template, access, permission, success, request, filterRoute, branchScoped, notVersioned, Set.copyOf(shared), versionField, keyed);
    }

    /**
     * M-02 catalog: a list of objects that belong to no organization (the product catalog). It need not hold the
     * objects of this check, because none of them is an organization's. Never use it for a list of an organization's data.
     */
    public RouteEntry sharedList() {
        return sharedObject(SHARED_LIST);
    }

    /**
     * D-33: a {@code POST} that changes nothing (the checkout preview). It needs the read permission, and the checks expect
     * it to leave the data as it was. Never use it for a route that writes.
     */
    public RouteEntry readOnlyPost() {
        return sharedObject(READ_ONLY_POST);
    }

    /**
     * D-40: a {@code POST} that every role of the organization may make, because it records only the caller's own use of the
     * screens (the active time of {@code PURCHASES_READ}). The checks then do not ask for a role that is refused; everything
     * else (anonymous, CSRF, outsider, former member, the data changes) is checked as for any write. Never use it for a route
     * that changes what the organization owns.
     */
    public RouteEntry recordsOwnUsage() {
        return sharedObject(OWN_USAGE);
    }

    /** M-04: the route needs an {@code Idempotency-Key}; the checks send a new one with every request. */
    public RouteEntry idempotent() {
        return new RouteEntry(method, template, access, permission, success, request, filterRoute, branchScoped, notVersioned, sharedObjects, versionField, true);
    }

    public RouteKey key() {
        return new RouteKey(method, template);
    }

    public boolean changesState() {
        return !(method == HttpMethod.GET || method == HttpMethod.HEAD || method == HttpMethod.OPTIONS)
                && !sharedObjects.contains(READ_ONLY_POST);
    }

    boolean requiresVersion() {
        return (method == HttpMethod.PATCH || method == HttpMethod.PUT) && !notVersioned;
    }

    @Override
    public String toString() {
        return key().toString();
    }
}
