package kz.optibuy.routes;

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
 * @param notVersioned a {@code PATCH} or {@code PUT} that takes no {@code version}. The contract asks for one on
 *        every such route, so this is an exception somebody has to justify.
 */
public record RouteEntry(HttpMethod method, String template, RouteAccess access, Permission permission, int success,
        Function<RouteWorld, RouteRequest> request, boolean filterRoute, boolean branchScoped, boolean notVersioned) {

    public static RouteEntry publicRoute(HttpMethod method, String template, int success, Function<RouteWorld, RouteRequest> request) {
        return new RouteEntry(method, template, RouteAccess.PUBLIC, null, success, request, false, false, false);
    }

    public static RouteEntry authenticated(HttpMethod method, String template, int success, Function<RouteWorld, RouteRequest> request) {
        return new RouteEntry(method, template, RouteAccess.AUTHENTICATED, null, success, request, false, false, false);
    }

    public static RouteEntry organization(HttpMethod method, String template, Permission permission, int success,
            Function<RouteWorld, RouteRequest> request) {
        return new RouteEntry(method, template, RouteAccess.ORGANIZATION, permission, success, request, false, false, false);
    }

    public static RouteEntry staff(HttpMethod method, String template, int success, Function<RouteWorld, RouteRequest> request) {
        return new RouteEntry(method, template, RouteAccess.STAFF, null, success, request, false, false, false);
    }

    public RouteEntry handledByFilter() {
        return new RouteEntry(method, template, access, permission, success, request, true, branchScoped, notVersioned);
    }

    public RouteEntry limitedByBranchScope() {
        return new RouteEntry(method, template, access, permission, success, request, filterRoute, true, notVersioned);
    }

    public RouteEntry withoutVersion() {
        return new RouteEntry(method, template, access, permission, success, request, filterRoute, branchScoped, true);
    }

    public RouteKey key() {
        return new RouteKey(method, template);
    }

    public boolean changesState() {
        return !(method == HttpMethod.GET || method == HttpMethod.HEAD || method == HttpMethod.OPTIONS);
    }

    boolean requiresVersion() {
        return (method == HttpMethod.PATCH || method == HttpMethod.PUT) && !notVersioned;
    }

    @Override
    public String toString() {
        return key().toString();
    }
}
