package kz.optibuy.routes;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import org.springframework.http.server.PathContainer;
import org.springframework.web.util.pattern.PathPatternParser;

import com.jayway.jsonpath.JsonPath;

import kz.optibuy.identity.MembershipRole;
import kz.optibuy.routes.RouteTransport.Answer;
import kz.optibuy.routes.RouteTransport.Csrf;
import kz.optibuy.routes.RouteTransport.Session;

/**
 * Runs one route through the matrix: anonymous, no CSRF, wrong CSRF, outsider, member without the
 * permission, authorized. A status alone proves little, so:
 * <ul>
 *   <li>the positive control runs first, with the same fixture: if the request itself is wrong, it fails there;</li>
 *   <li>an error is checked by its code too: a 403 from CSRF is not a 403 from permissions;</li>
 *   <li>a refusal must come from the route under test, not from a 404 for a mistyped path;</li>
 *   <li>after a refused change, the state is read back and must be the same;</li>
 *   <li>500 fails everywhere.</li>
 * </ul>
 */
public final class RouteChecks {

    private final RouteEntry entry;
    private final RouteTransport transport;

    private RouteChecks(RouteEntry entry, RouteTransport transport) {
        this.entry = entry;
        this.transport = transport;
    }

    /** @throws AssertionError naming the route and the scenario that failed */
    public static void check(RouteEntry entry, RouteTransport transport) {
        new RouteChecks(entry, transport).run();
    }

    private void run() {
        if (entry.access() == RouteAccess.STAFF) {
            throw new AssertionError(entry + ": there is no staff model before B1-11. Write the staff check with it: "
                    + "staff succeeds, a non-staff user and an organization OWNER get 404");
        }
        if (entry.branchScoped()) {
            throw new AssertionError(entry + ": there is no branchScope before B1-09. Write the check with it: "
                    + "a branch out of scope gets 404");
        }
        switch (entry.access()) {
            case PUBLIC -> publicRoute();
            case AUTHENTICATED -> authenticatedRoute();
            case ORGANIZATION -> organizationRoute();
            default -> throw new AssertionError(entry + ": unknown access " + entry.access());
        }
    }

    private void publicRoute() {
        RouteWorld world = new RouteWorld(transport);
        expectSuccess("positive control, no session", call(world.anonymous(), request(world), Csrf.VALID));
        if (entry.changesState()) {
            csrfRefused(world.anonymous(), world);
        }
    }

    private void authenticatedRoute() {
        RouteWorld world = new RouteWorld(transport);
        expectSuccess("positive control, logged in", call(world.outsider, request(world), Csrf.VALID));
        expect("no session", call(world.anonymous(), request(world), Csrf.VALID), 401, "UNAUTHENTICATED", false);
        if (entry.changesState()) {
            csrfRefused(world.outsider, world);
        }
    }

    private void organizationRoute() {
        if (entry.permission() == null) {
            throw new AssertionError(entry + ": a route of an organization must name its permission");
        }
        List<MembershipRole> allowed = Arrays.stream(MembershipRole.values()).filter(role -> role.grants(entry.permission())).toList();
        List<MembershipRole> refused = Arrays.stream(MembershipRole.values()).filter(role -> !role.grants(entry.permission())).toList();
        if (allowed.isEmpty()) {
            throw new AssertionError(entry + ": no role has " + entry.permission() + ", so nothing can prove the route works");
        }

        // each allowed role in a world of its own: a positive control can use up its object
        for (MembershipRole role : allowed) {
            RouteWorld world = new RouteWorld(transport);
            RouteRequest request = organizationRequest(world);
            Session actor = world.withRole(role);
            String before = world.snapshot();
            expectSuccess("positive control, " + role, call(actor, request, Csrf.VALID));
            String after = world.snapshot();
            if (entry.changesState() && before.equals(after)) {
                throw new AssertionError(entry + ": positive control, " + role + ": answered success but changed nothing");
            }
            if (!entry.changesState() && !before.equals(after)) {
                throw new AssertionError(entry + ": positive control, " + role + ": a read changed the state");
            }
        }

        RouteWorld world = new RouteWorld(transport);
        RouteRequest request = organizationRequest(world);
        // the members are added now, or adding them would look like a change the refusals let through
        refused.forEach(world::withRole);
        String before = world.snapshot();

        expect("no session", call(world.anonymous(), request, Csrf.VALID), 401, "UNAUTHENTICATED", false);
        if (entry.changesState()) {
            // the owner may do this, so only CSRF can be the reason
            csrfRefused(world.owner, world);
        }
        stateIsTheSame("no session or CSRF", before, world);

        Answer outsider = call(world.outsider, request, Csrf.VALID);
        expect("outsider", outsider, 404, "NOT_FOUND", true);
        stateIsTheSame("outsider", before, world);

        // a foreign organization and one that does not exist must look the same
        String anotherPath = request.uri().replace(world.organization.toString(), UUID.randomUUID().toString());
        Answer missing = call(world.outsider, new RouteRequest(anotherPath, request.body()), Csrf.VALID);
        expect("missing organization", missing, 404, "NOT_FOUND", true);
        if (!JsonPath.<String>read(outsider.body(), "$.detail").equals(JsonPath.read(missing.body(), "$.detail"))) {
            throw new AssertionError(entry + ": a foreign organization can be told from a missing one: " + outsider.body() + " / " + missing.body());
        }

        if (entry.foreignObject() != null) {
            Answer foreign = call(world.outsider, entry.foreignObject().apply(world), Csrf.VALID);
            expect("foreign object through the outsider's own organization", foreign, 404, "NOT_FOUND", true);
            stateIsTheSame("foreign object", before, world);
        }

        for (MembershipRole role : refused) {
            expect("member without the permission, " + role, call(world.withRole(role), request, Csrf.VALID), 403, "ACCESS_DENIED", true);
            stateIsTheSame("member without the permission, " + role, before, world);
        }
    }

    private RouteRequest organizationRequest(RouteWorld world) {
        RouteRequest request = request(world);
        if (!request.path().contains(world.organization.toString())) {
            throw new AssertionError(entry + ": the fixture must aim at the organization under test, but goes to " + request.uri());
        }
        return request;
    }

    private RouteRequest request(RouteWorld world) {
        if (entry.request() == null) {
            throw new AssertionError(entry + ": no valid request in the registry");
        }
        RouteRequest request = entry.request().apply(world);
        boolean matches = PathPatternParser.defaultInstance.parse(entry.template()).matches(PathContainer.parsePath(request.path()));
        if (!matches) {
            throw new AssertionError(entry + ": the fixture goes to " + request.uri() + ", which is another route");
        }
        return request;
    }

    private void csrfRefused(Session session, RouteWorld world) {
        RouteRequest request = request(world);
        expect("no CSRF token", call(session, request, Csrf.MISSING), 403, "CSRF_INVALID", false);
        expect("wrong CSRF token", call(session, request, Csrf.WRONG), 403, "CSRF_INVALID", false);
    }

    private Answer call(Session session, RouteRequest request, Csrf csrf) {
        return session.call(entry.method(), request.uri(), request.body(), csrf);
    }

    private void expectSuccess(String scenario, Answer answer) {
        if (answer.status() != entry.success()) {
            throw new AssertionError(entry + ": " + scenario + ": expected " + entry.success() + ", got " + answer.status()
                    + ". The request of this entry is not valid or does not reach the route, so its refusals would prove nothing: " + answer.body());
        }
        reachedTheRoute(scenario, answer);
    }

    private void expect(String scenario, Answer answer, int status, String code, boolean reachesRoute) {
        String actualCode = codeOf(answer);
        if (answer.status() != status || !code.equals(actualCode)) {
            throw new AssertionError(entry + ": " + scenario + ": expected " + status + " " + code + ", got " + answer.status() + " " + actualCode
                    + (answer.status() == 400 ? ". A 400 is no proof of access: the request of this entry is not valid" : "")
                    + (answer.status() >= 500 ? ". A 500 is never an acceptable refusal" : "") + ": " + answer.body());
        }
        if (reachesRoute) {
            reachedTheRoute(scenario, answer);
        }
    }

    /** A 404 for a path that nothing serves would look just like a refusal. */
    private void reachedTheRoute(String scenario, Answer answer) {
        if (!entry.filterRoute() && answer.matchedRoute() != null && !entry.template().equals(answer.matchedRoute())) {
            throw new AssertionError(entry + ": " + scenario + ": the answer came from " + answer.matchedRoute());
        }
    }

    private void stateIsTheSame(String scenario, String before, RouteWorld world) {
        if (!before.equals(world.snapshot())) {
            throw new AssertionError(entry + ": " + scenario + ": refused, but the state changed");
        }
    }

    private static String codeOf(Answer answer) {
        try {
            return JsonPath.read(answer.body(), "$.code");
        } catch (RuntimeException notAProblem) {
            return null;
        }
    }
}
