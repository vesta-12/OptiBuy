package kz.optibuy.routes;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.server.PathContainer;
import org.springframework.util.MultiValueMap;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

import com.jayway.jsonpath.JsonPath;

import kz.optibuy.identity.MembershipRole;
import kz.optibuy.routes.RouteTransport.Answer;
import kz.optibuy.routes.RouteTransport.Csrf;
import kz.optibuy.routes.RouteTransport.Session;

/**
 * Runs one route through the matrix: anonymous, no CSRF, wrong CSRF, outsider, missing organization, foreign
 * nested object, member without the permission, former member, authorized. A status alone proves little, so:
 * <ul>
 *   <li>the positive control runs first, with the same fixture: if the request itself is wrong, it fails there;</li>
 *   <li>an error is checked by its code too: a 403 from CSRF is not a 403 from permissions;</li>
 *   <li>a refusal must come from the route under test, not from a 404 for a path nothing serves;</li>
 *   <li>after a refusal and after a read, all data in the database must be the same;</li>
 *   <li>an answer must not hold what belongs to another organization;</li>
 *   <li>a stale version is replayed on {@code PATCH} and {@code PUT};</li>
 *   <li>500 fails everywhere.</li>
 * </ul>
 * It sees only what the request of the entry holds: an id of another organization in a body or a query needs a
 * test of its own, and so does a route that remembers something after its first use. See "Реестр маршрутов" in
 * {@code docs/architecture/backend.md}.
 */
public final class RouteChecks {

    private final RouteEntry entry;
    private final RouteTransport transport;
    private final DatabaseState database;

    private RouteChecks(RouteEntry entry, RouteTransport transport, DatabaseState database) {
        this.entry = entry;
        this.transport = transport;
        this.database = database;
    }

    /** @throws AssertionError naming the route and the scenario that failed */
    public static void check(RouteEntry entry, RouteTransport transport, DatabaseState database) {
        new RouteChecks(entry, transport, database).run();
    }

    private void run() {
        if (entry.branchScoped()) {
            throw new AssertionError(entry + ": there is no branchScope before B1-09. Write the check with it: "
                    + "a branch out of scope gets 404");
        }
        switch (entry.access()) {
            case PUBLIC -> publicRoute();
            case AUTHENTICATED -> authenticatedRoute();
            case ORGANIZATION -> organizationRoute();
            case STAFF -> staffRoute();
            default -> throw new AssertionError(entry + ": unknown access " + entry.access());
        }
    }

    /**
     * M-04 staff: {@code /api/admin/**} is for operators. An operator succeeds; without a session it is 401; anybody who is
     * not staff, an organization OWNER included, gets the 404 of a path that is not there. An object that is missing and a
     * supplier that manages itself answer the same 404 for the operator, so neither reveals the other.
     */
    private void staffRoute() {
        RouteWorld world = newWorld();
        succeeds("positive control, operator", world.operator(), request(world), world, world.outsiderMarkers(), world.staffMarkers());

        RouteWorld other = newWorld();
        RouteRequest request = request(other);
        refused("no session", other.anonymous(), request, Csrf.VALID, 401, "UNAUTHENTICATED", false, other);
        if (entry.changesState()) {
            csrfRefused(other.operator(), other);
        }
        refused("an organization OWNER, not staff", other.owner, request, Csrf.VALID, 404, "NOT_FOUND", true, other);
        refused("another organization's OWNER, not staff", other.outsider, request, Csrf.VALID, 404, "NOT_FOUND", true, other);

        for (String variable : variables(request).keySet()) {
            Answer missing = refused("missing " + variable, other.operator(),
                    withVariables(request, Map.of(variable, UUID.randomUUID().toString()), other.outsiderOrganization),
                    Csrf.VALID, 404, "NOT_FOUND", true, other);
            if ("supplierId".equals(variable)) {
                Answer managed = refused("a supplier that manages itself", other.operator(),
                        withVariables(request, Map.of(variable, other.managedSupplier().toString()), other.outsiderOrganization),
                        Csrf.VALID, 404, "NOT_FOUND", true, other);
                sameDetail("a supplier that manages itself can be told from a missing one", managed, missing);
            }
        }
    }

    private Answer send(Session session, RouteRequest request, Csrf csrf) {
        Map<String, String> headers = entry.keyed() ? Map.of("Idempotency-Key", UUID.randomUUID().toString()) : Map.of();
        return session.call(entry.method(), request.uri(), request.body(), csrf, headers);
    }

    /** M-03 supplier: the routes of the supplier cabinet run in a world of supplier organizations, all others in a café's. */
    private RouteWorld newWorld() {
        return new RouteWorld(transport, database, entry.template().contains("/supplier/") ? "SUPPLIER" : "CAFE");
    }

    private void publicRoute() {
        RouteWorld world = newWorld();
        succeeds("positive control, no session", world.anonymous(), request(world), world, Set.of(), Set.of());
        if (entry.changesState()) {
            csrfRefused(world.anonymous(), world);
        }
    }

    private void authenticatedRoute() {
        RouteWorld world = newWorld();
        RouteRequest request = request(world);
        // the outsider is logged in like anyone else, and nothing of the other organization is theirs
        succeeds("positive control, logged in", world.outsider, request, world, world.victimMarkers(), world.outsiderMarkers());
        refused("no session", world.anonymous(), request(world), Csrf.VALID, 401, "UNAUTHENTICATED", false, world);
        if (entry.changesState()) {
            csrfRefused(world.outsider, world);
        }
    }

    private void organizationRoute() {
        if (entry.permission() == null) {
            throw new AssertionError(entry + ": a route of an organization must name its permission");
        }
        List<MembershipRole> allowed = Arrays.stream(MembershipRole.values()).filter(role -> role.grants(entry.permission())).toList();
        List<MembershipRole> denied = Arrays.stream(MembershipRole.values()).filter(role -> !role.grants(entry.permission())).toList();
        if (allowed.isEmpty()) {
            throw new AssertionError(entry + ": no role has " + entry.permission() + ", so nothing can prove the route works");
        }
        if (entry.changesState() && denied.isEmpty()) {
            throw new AssertionError(entry + ": every role may change this, so nothing shows that the permission is checked");
        }

        // each allowed role in a world of its own: a positive control can use up its object
        for (MembershipRole role : allowed) {
            RouteWorld world = newWorld();
            RouteRequest request = organizationRequest(world);
            succeeds("positive control, " + role, world.withRole(role), request, world, world.outsiderMarkers(), world.victimMarkers());
        }

        RouteWorld world = newWorld();
        RouteRequest request = organizationRequest(world);

        refused("no session", world.anonymous(), request, Csrf.VALID, 401, "UNAUTHENTICATED", false, world);
        if (entry.changesState()) {
            // the owner may do this, so only CSRF can be the reason
            csrfRefused(world.owner, world);
        }

        Answer outsider = refused("outsider", world.outsider, request, Csrf.VALID, 404, "NOT_FOUND", true, world);
        Answer missing = refused("missing organization", world.outsider, withVariables(request, Map.of(), UUID.randomUUID()),
                Csrf.VALID, 404, "NOT_FOUND", true, world);
        sameDetail("a foreign organization can be told from a missing one", outsider, missing);

        foreignObjects(world, request);
        if (checksInnerObject(entry)) {
            innerObject(world, request);
        }

        for (MembershipRole role : denied) {
            refused("member without the permission, " + role, world.withRole(role), request, Csrf.VALID, 403, "ACCESS_DENIED", true, world);
        }

        formerMember(world, request, allowed.getLast());
    }

    /**
     * The IDOR check. The outsider has every permission in their own organization, so going through its path
     * passes the membership check, and only the check of the object itself is left. The request is made from
     * the fixture, not written by hand, so it always aims at the real object of the positive control.
     */
    private void foreignObjects(RouteWorld world, RouteRequest request) {
        for (String variable : variables(request).keySet()) {
            if (RouteEntry.ORGANIZATION_VARIABLES.contains(variable) || entry.sharedObjects().contains(variable)) {
                continue;
            }
            Answer real = refused("foreign " + variable + " through the outsider's own organization", world.outsider,
                    withVariables(request, Map.of(), world.outsiderOrganization), Csrf.VALID, 404, "NOT_FOUND", true, world);
            Answer absent = refused("missing " + variable + " through the outsider's own organization", world.outsider,
                    withVariables(request, Map.of(variable, UUID.randomUUID().toString()), world.outsiderOrganization), Csrf.VALID, 404, "NOT_FOUND", true, world);
            sameDetail("a foreign " + variable + " can be told from a missing one", real, absent);
        }
    }

    /**
     * M-05 carts: the routes with an object inside another object of the same organization ({@code …/carts/{cartId}/items/{itemId}}).
     * {@link RouteCoverage} lets such a route pass only if it is listed here, because only this check looks at the inner id.
     */
    static final Set<RouteKey> INNER_OBJECT_CHECKED = Set.of(
            new RouteKey(org.springframework.http.HttpMethod.PATCH, "/api/organizations/{organizationId}/carts/{cartId}/items/{itemId}"),
            new RouteKey(org.springframework.http.HttpMethod.DELETE, "/api/organizations/{organizationId}/carts/{cartId}/items/{itemId}"),
            // M-08: a calculation is looked up by its id inside its need
            new RouteKey(org.springframework.http.HttpMethod.GET, "/api/organizations/{organizationId}/carts/{cartId}/calculations/{calculationId}"),
            // M-09: a sub-order is looked up through its purchase, an item through its need
            new RouteKey(org.springframework.http.HttpMethod.PUT, "/api/organizations/{organizationId}/purchases/{purchaseId}/sub-orders/{subOrderId}/request-text"),
            new RouteKey(org.springframework.http.HttpMethod.POST, "/api/organizations/{organizationId}/purchases/{purchaseId}/sub-orders/{subOrderId}/request-text/reset"),
            new RouteKey(org.springframework.http.HttpMethod.POST, "/api/organizations/{organizationId}/purchases/{purchaseId}/sub-orders/{subOrderId}/marks"),
            new RouteKey(org.springframework.http.HttpMethod.GET, "/api/organizations/{organizationId}/carts/{cartId}/items/{itemId}/request-text"));

    static boolean checksInnerObject(RouteEntry entry) {
        return INNER_OBJECT_CHECKED.contains(entry.key());
    }

    /**
     * The inner object is looked up through its parent: with the real organization and the real outer object, but an
     * inner id that is not in it, the answer is {@code 404} like for any missing object, and nothing changes. A member
     * who may do the change is used, so only the inner id can be the reason.
     */
    private void innerObject(RouteWorld world, RouteRequest request) {
        java.util.regex.Matcher variable = java.util.regex.Pattern.compile("\\{([a-zA-Z]+)}").matcher(entry.template());
        String inner = null;
        while (variable.find()) {
            inner = variable.group(1);
        }
        refused("missing " + inner + " inside the real object", world.owner, withVariables(request,
                Map.of(inner, UUID.randomUUID().toString()), world.organization), Csrf.VALID, 404, "NOT_FOUND", true, world);
    }

    /** Access goes away with the membership, in the session that is already open. */
    private void formerMember(RouteWorld world, RouteRequest request, MembershipRole role) {
        RouteWorld.Member member = world.newMember(role);
        if (!entry.changesState()) {
            succeeds("former member, while still a member", member.session(), request, world, world.outsiderMarkers(), world.victimMarkers());
        }
        world.remove(member);
        refused("former member, in the same session", member.session(), request, Csrf.VALID, 404, "NOT_FOUND", true, world);
    }

    private void csrfRefused(Session session, RouteWorld world) {
        RouteRequest request = request(world);
        refused("no CSRF token", session, request, Csrf.MISSING, 403, "CSRF_INVALID", false, world);
        refused("wrong CSRF token", session, request, Csrf.WRONG, 403, "CSRF_INVALID", false, world);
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
        if (!pattern().matches(PathContainer.parsePath(request.path()))) {
            throw new AssertionError(entry + ": the fixture goes to " + request.uri() + ", which is another route");
        }
        listSeesTheNewestObjects(request);
        return request;
    }

    /**
     * The search for data of other organizations sees one page, and the database of the tests is big. Sorted by a
     * name, the page would hold other rows, so a leak would not show.
     */
    private void listSeesTheNewestObjects(RouteRequest request) {
        MultiValueMap<String, String> query = UriComponentsBuilder.fromUriString(request.uri()).build().getQueryParams();
        if (!query.containsKey("page") && !query.containsKey("sort")) {
            return;
        }
        String sort = query.getFirst("sort");
        boolean firstPage = "0".equals(query.getFirst("page"));
        boolean newestFirst = sort != null && sort.matches("(?i)[a-zA-Z]+At,desc");
        if (!firstPage || !newestFirst) {
            throw new AssertionError(entry + ": a list in a fixture must ask for page 0 and sort by a date, newest first, "
                    + "or the objects of this check are not on its page: " + request.uri());
        }
    }

    /** A list without the objects of this check says nothing about whose objects it shows. */
    private void listHoldsTheObjectsOfThisCheck(String scenario, Answer answer, Set<String> theirs) {
        if (entry.sharedObjects().contains(RouteEntry.SHARED_LIST)) {
            return; // M-02 catalog: the list belongs to nobody
        }
        if (answer.body().contains("\"items\":") && theirs.stream().noneMatch(answer.body()::contains)) {
            throw new AssertionError(entry + ": " + scenario + ": the list does not hold the objects of this check, "
                    + "so finding nothing foreign in it proves nothing: " + answer.body());
        }
    }

    private PathPattern pattern() {
        return PathPatternParser.defaultInstance.parse(entry.template());
    }

    private Map<String, String> variables(RouteRequest request) {
        return pattern().matchAndExtract(PathContainer.parsePath(request.path())).getUriVariables();
    }

    /** The same request with other values, by the name of the variable: a text replace could hit the wrong part. */
    private RouteRequest withVariables(RouteRequest request, Map<String, String> changed, UUID organization) {
        Map<String, String> values = new HashMap<>(variables(request));
        values.putAll(changed);
        values.keySet().stream().filter(RouteEntry.ORGANIZATION_VARIABLES::contains).toList()
                .forEach(variable -> values.put(variable, organization.toString()));
        String path = UriComponentsBuilder.fromPath(entry.template()).encode().buildAndExpand(values).toUriString();
        int query = request.uri().indexOf('?');
        return new RouteRequest(query < 0 ? path : path + request.uri().substring(query), request.body());
    }

    private void succeeds(String scenario, Session session, RouteRequest request, RouteWorld world, Set<String> notTheirs, Set<String> theirs) {
        String before = database.fingerprint();
        Answer answer = send(session, request, Csrf.VALID);
        if (answer.status() != entry.success()) {
            throw new AssertionError(entry + ": " + scenario + ": expected " + entry.success() + ", got " + answer.status()
                    + ". The request of this entry is not valid or does not reach the route, so its refusals would prove nothing: " + answer.body());
        }
        reachedTheRoute(scenario, answer);
        holdsNothingOf(scenario, answer, notTheirs);
        listHoldsTheObjectsOfThisCheck(scenario, answer, theirs);
        String after = database.fingerprint();
        if (!entry.changesState() && !before.equals(after)) {
            throw new AssertionError(entry + ": " + scenario + ": a read changed the data");
        }
        // a logged-in or public change can leave only its session behind: logging in and out write nothing else
        if ((entry.access() == RouteAccess.ORGANIZATION || entry.access() == RouteAccess.STAFF) && entry.changesState() && before.equals(after)) {
            throw new AssertionError(entry + ": " + scenario + ": answered success but changed nothing");
        }
        if (entry.requiresVersion() && scenario.startsWith("positive control")) {
            staleVersionReplayed(scenario, session, request, world);
        }
    }

    /** The version of the fixture is stale now that it has been used. This is the bug {@code VersionCheck} is for. */
    private void staleVersionReplayed(String scenario, Session session, RouteRequest request, RouteWorld world) {
        if (!(request.body() instanceof Map<?, ?> body) || !(body.get(entry.versionField()) instanceof Number version)) {
            throw new AssertionError(entry + ": the contract asks for a version on PATCH and PUT, and this request has no "
                    + entry.versionField() + ". If it is named otherwise, use withVersionField(). If this route really has none, say why with withoutVersion()");
        }
        refused(scenario + ", the same request again with a stale version", session, request, Csrf.VALID, 409, "CONCURRENT_MODIFICATION", true, world);
        Map<Object, Object> ahead = new HashMap<>(body);
        ahead.put(entry.versionField(), version.longValue() + 100);
        refused(scenario + ", a version from the future", session, new RouteRequest(request.uri(), ahead), Csrf.VALID, 409, "CONCURRENT_MODIFICATION", true, world);
    }

    private Answer refused(String scenario, Session session, RouteRequest request, Csrf csrf, int status, String code, boolean reachesRoute, RouteWorld world) {
        String before = database.fingerprint();
        Answer answer = send(session, request, csrf);
        String actualCode = codeOf(answer);
        if (answer.status() != status || !code.equals(actualCode)) {
            throw new AssertionError(entry + ": " + scenario + ": expected " + status + " " + code + ", got " + answer.status() + " " + actualCode
                    + (answer.status() == 400 ? ". A 400 is no proof of access: the request of this entry is not valid" : "")
                    + (answer.status() >= 500 ? ". A 500 is never an acceptable refusal" : "") + ": " + answer.body());
        }
        if (reachesRoute) {
            reachedTheRoute(scenario, answer);
        }
        // the path is echoed in "instance", so a refusal holds the id it was asked about, and only that
        holdsNothingOf(scenario, answer, world.victimNames());
        if (!before.equals(database.fingerprint())) {
            throw new AssertionError(entry + ": " + scenario + ": refused, but the data changed");
        }
        return answer;
    }

    /** A 404 for a path that nothing serves would look just like a refusal. */
    private void reachedTheRoute(String scenario, Answer answer) {
        if (!entry.filterRoute() && answer.matchedRoute() != null && !entry.template().equals(answer.matchedRoute())) {
            throw new AssertionError(entry + ": " + scenario + ": the answer came from " + answer.matchedRoute());
        }
    }

    private void holdsNothingOf(String scenario, Answer answer, Set<String> notTheirs) {
        for (String marker : notTheirs) {
            if (answer.body().contains(marker)) {
                throw new AssertionError(entry + ": " + scenario + ": the answer holds data of another organization (" + marker + "): " + answer.body());
            }
        }
    }

    private void sameDetail(String problem, Answer first, Answer second) {
        if (!JsonPath.<String>read(first.body(), "$.detail").equals(JsonPath.read(second.body(), "$.detail"))) {
            throw new AssertionError(entry + ": " + problem + ": " + first.body() + " / " + second.body());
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
