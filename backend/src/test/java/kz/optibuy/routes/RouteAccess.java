package kz.optibuy.routes;

/** Who a route is for. See {@code docs/architecture/backend.md}, "Реестр маршрутов". */
public enum RouteAccess {

    /** No session needed. CSRF still applies to changes. */
    PUBLIC,

    /** Any logged-in user, working only with their own data. */
    AUTHENTICATED,

    /** A member of the organization in the path with the permission: an outsider gets 404, a member without it 403. */
    ORGANIZATION,

    /** Platform staff, {@code /api/admin/**} (M-04): an operator succeeds, anybody else gets 404 (an organization OWNER too). */
    STAFF
}
