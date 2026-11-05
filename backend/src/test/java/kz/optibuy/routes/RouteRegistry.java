package kz.optibuy.routes;

import static org.springframework.http.HttpMethod.DELETE;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.PATCH;
import static org.springframework.http.HttpMethod.POST;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import kz.optibuy.identity.Permission;

/**
 * Every API route and what it promises. A route that is not here fails the build, see
 * {@code RouteRegistryCoverageTests}, and every entry is run through {@code RouteChecks}.
 * <p>
 * A PR that adds or changes a route updates this list in the same PR ({@code AGENTS.md}). How to write an
 * entry: {@code docs/architecture/backend.md}, "Реестр маршрутов".
 */
public final class RouteRegistry {

    private static final String ORGANIZATION = "/api/organizations/{organizationId}";

    public static final List<RouteEntry> ALL = List.of(
            // ------------------------------------------------------------ public
            RouteEntry.publicRoute(GET, "/api/auth/csrf", 200, w -> RouteRequest.of("/api/auth/csrf")),
            RouteEntry.publicRoute(POST, "/api/auth/register", 201, w -> RouteRequest.of("/api/auth/register",
                    Map.of("email", RouteWorld.uniqueEmail(), "password", RouteWorld.PASSWORD, "displayName", "Route Check"))),
            RouteEntry.publicRoute(POST, "/api/auth/login", 200, w -> RouteRequest.of("/api/auth/login",
                    Map.of("email", w.registeredEmail, "password", RouteWorld.PASSWORD))),
            RouteEntry.publicRoute(POST, "/api/auth/logout", 204, w -> RouteRequest.of("/api/auth/logout")).handledByFilter(),

            // ------------------------------------------------------------ any logged-in user, own data only
            RouteEntry.authenticated(GET, "/api/auth/me", 200, w -> RouteRequest.of("/api/auth/me")),
            RouteEntry.authenticated(POST, "/api/organizations", 201, w -> RouteRequest.of("/api/organizations",
                    Map.of("name", "Route Check " + UUID.randomUUID(), "type", "CAFE"))),
            RouteEntry.authenticated(GET, "/api/organizations", 200, w -> RouteRequest.of("/api/organizations?page=0&size=20")),

            // ------------------------------------------------------------ one organization
            RouteEntry.organization(GET, ORGANIZATION, Permission.ORGANIZATION_READ, 200,
                    w -> RouteRequest.of("/api/organizations/" + w.organization)),
            RouteEntry.organization(PATCH, ORGANIZATION, Permission.ORGANIZATION_UPDATE, 200,
                    w -> RouteRequest.of("/api/organizations/" + w.organization,
                            Map.of("name", "Renamed " + UUID.randomUUID(), "version", w.organizationVersion()))),
            RouteEntry.organization(GET, ORGANIZATION + "/members", Permission.MEMBERS_READ, 200,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/members?page=0&size=20")),
            RouteEntry.organization(POST, ORGANIZATION + "/members", Permission.MEMBERS_MANAGE, 201,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/members",
                            Map.of("email", w.registeredEmail, "role", "MEMBER"))),
            RouteEntry.organization(DELETE, ORGANIZATION + "/members/{membershipId}", Permission.MEMBERS_MANAGE, 204,
                    w -> RouteRequest.of("/api/organizations/" + w.organization + "/members/" + w.removableMembership))
                    .withForeignObject(w -> RouteRequest.of(
                            "/api/organizations/" + w.outsiderOrganization + "/members/" + w.removableMembership)));

    private RouteRegistry() {
    }
}
