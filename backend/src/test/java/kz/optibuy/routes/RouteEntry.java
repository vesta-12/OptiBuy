package kz.optibuy.routes;

import java.util.function.Function;

import org.springframework.http.HttpMethod;

import kz.optibuy.identity.Permission;

/**
 * What one route promises and a request to test it with.
 *
 * @param success the exact status of the positive control
 * @param request a fully valid request against the objects of a {@link RouteWorld}
 * @param foreignObject for a nested object: the same request through the outsider's own organization, aimed
 *        at an object of the victim, which is how an IDOR looks. Null when the route has no nested object.
 * @param filterRoute handled by a security filter, so it is not in {@code RequestMappingHandlerMapping}
 * @param branchScoped limited by {@code branchScope}. Nothing has it before {@code B1-09}, and until the check
 *        for it is written such a route does not pass.
 */
public record RouteEntry(HttpMethod method, String template, RouteAccess access, Permission permission, int success,
        Function<RouteWorld, RouteRequest> request, Function<RouteWorld, RouteRequest> foreignObject,
        boolean filterRoute, boolean branchScoped) {

    public static RouteEntry publicRoute(HttpMethod method, String template, int success, Function<RouteWorld, RouteRequest> request) {
        return new RouteEntry(method, template, RouteAccess.PUBLIC, null, success, request, null, false, false);
    }

    public static RouteEntry authenticated(HttpMethod method, String template, int success, Function<RouteWorld, RouteRequest> request) {
        return new RouteEntry(method, template, RouteAccess.AUTHENTICATED, null, success, request, null, false, false);
    }

    public static RouteEntry organization(HttpMethod method, String template, Permission permission, int success,
            Function<RouteWorld, RouteRequest> request) {
        return new RouteEntry(method, template, RouteAccess.ORGANIZATION, permission, success, request, null, false, false);
    }

    public static RouteEntry staff(HttpMethod method, String template, int success, Function<RouteWorld, RouteRequest> request) {
        return new RouteEntry(method, template, RouteAccess.STAFF, null, success, request, null, false, false);
    }

    public RouteEntry withForeignObject(Function<RouteWorld, RouteRequest> foreign) {
        return new RouteEntry(method, template, access, permission, success, request, foreign, filterRoute, branchScoped);
    }

    public RouteEntry handledByFilter() {
        return new RouteEntry(method, template, access, permission, success, request, foreignObject, true, branchScoped);
    }

    public RouteEntry limitedByBranchScope() {
        return new RouteEntry(method, template, access, permission, success, request, foreignObject, filterRoute, true);
    }

    public RouteKey key() {
        return new RouteKey(method, template);
    }

    public boolean changesState() {
        return !(method == HttpMethod.GET || method == HttpMethod.HEAD || method == HttpMethod.OPTIONS);
    }

    @Override
    public String toString() {
        return key().toString();
    }
}
