package kz.optibuy.routes;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import org.springframework.http.HttpMethod;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/** Compares what the application really serves with what the registry says. Pure, so it can be run on wrong input. */
public final class RouteCoverage {

    /**
     * Not application routes. Exact pairs on purpose: a pattern here could hide a real route. The handler is
     * checked too, so a new controller on {@code /error} would not get through.
     */
    private static final Map<String, String> FRAMEWORK_ROUTES = Map.of("/error", "kz.optibuy.shared.api.ApiErrorController");

    private static final Pattern VARIABLE = Pattern.compile("\\{\\*?([^}/:]+)[^}/]*}");

    private RouteCoverage() {
    }

    public record Discovery(Set<RouteKey> routes, List<String> problems) {
    }

    /** Everything in the given mappings, with every pattern and method on its own. */
    public static Discovery discover(Collection<RequestMappingHandlerMapping> mappings) {
        Map<RouteKey, HandlerMethod> routes = new HashMap<>();
        List<String> problems = new ArrayList<>();
        for (RequestMappingHandlerMapping mapping : mappings) {
            for (Map.Entry<RequestMappingInfo, HandlerMethod> handler : mapping.getHandlerMethods().entrySet()) {
                RequestMappingInfo info = handler.getKey();
                for (String pattern : info.getPatternValues()) {
                    if (handler.getValue().getBeanType().getName().equals(FRAMEWORK_ROUTES.get(pattern))) {
                        continue;
                    }
                    Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
                    if (methods.isEmpty()) {
                        problems.add("mapped without an HTTP method, so it answers all of them: " + pattern + " in " + handler.getValue());
                    }
                    if (!info.getParamsCondition().isEmpty() || !info.getHeadersCondition().isEmpty()) {
                        problems.add("mapped by params or headers, which the registry cannot tell apart: " + pattern);
                    }
                    for (RequestMethod method : methods) {
                        RouteKey key = new RouteKey(HttpMethod.valueOf(method.name()), pattern);
                        HandlerMethod other = routes.putIfAbsent(key, handler.getValue());
                        if (other != null) {
                            // by consumes, produces, an API version or a condition of its own: one entry cannot speak for both
                            problems.add("two handlers share " + key + ", and the registry can only check one: " + other + " and " + handler.getValue());
                        }
                    }
                }
            }
        }
        return new Discovery(routes.keySet(), problems);
    }

    public static List<String> problems(Discovery discovery, List<RouteEntry> entries) {
        List<String> problems = new ArrayList<>(discovery.problems());
        Set<RouteKey> registered = new TreeSet<>(Comparator.comparing(RouteKey::toString));
        for (RouteEntry entry : entries) {
            if (!registered.add(entry.key())) {
                problems.add("registered twice: " + entry);
            }
            problems.addAll(ofEntry(entry));
            boolean served = discovery.routes().contains(entry.key());
            if (entry.filterRoute() && served) {
                problems.add("marked as handled by a filter, but a controller serves it: " + entry);
            }
            if (!entry.filterRoute() && !served) {
                problems.add("in the registry, but nothing serves it. Remove the entry or check the method: " + entry);
            }
        }
        discovery.routes().stream().filter(route -> !registered.contains(route)).sorted(Comparator.comparing(RouteKey::toString))
                .forEach(route -> problems.add("not in the registry. Add it to RouteRegistry with a valid request: " + route));
        return problems;
    }

    /** The class of a route must fit its path, so a new route cannot be registered as something easier to pass. */
    private static List<String> ofEntry(RouteEntry entry) {
        List<String> problems = new ArrayList<>();
        String template = entry.template();
        List<String> variables = VARIABLE.matcher(template).results().map(match -> match.group(1)).toList();
        boolean underOrganization = template.startsWith("/api/organizations/{");
        boolean namesOrganization = variables.stream().anyMatch(RouteEntry.ORGANIZATION_VARIABLES::contains);

        if (!template.startsWith("/api/")) {
            problems.add("outside /api, where the security rules say deny: " + entry);
        }
        if (template.contains("*")) {
            problems.add("a wildcard serves many paths, and one request cannot check them: " + entry);
        }
        if (template.startsWith("/api/admin") && entry.access() != RouteAccess.STAFF) {
            problems.add("/api/admin is for staff only: " + entry + " is " + entry.access());
        }
        if (entry.access() == RouteAccess.STAFF && !template.startsWith("/api/admin")) {
            problems.add("staff routes live under /api/admin: " + entry);
        }
        if ((underOrganization || namesOrganization) && entry.access() != RouteAccess.ORGANIZATION) {
            problems.add("has an organization in its path, so it must be ORGANIZATION: " + entry + " is " + entry.access());
        }
        if (underOrganization && (variables.isEmpty() || !RouteEntry.ORGANIZATION_VARIABLES.contains(variables.getFirst()))) {
            problems.add("name the organization organizationId (the contracts also write orgId, cafeOrgId, supplierOrgId), so the checks can tell it from a nested object: " + entry);
        }
        if (entry.access() == RouteAccess.ORGANIZATION && !namesOrganization) {
            problems.add("ORGANIZATION without the organization in its path: " + entry);
        }
        if (entry.access() == RouteAccess.ORGANIZATION && entry.permission() == null) {
            problems.add("ORGANIZATION without a permission: " + entry);
        }
        if (entry.access() != RouteAccess.ORGANIZATION && entry.permission() != null) {
            problems.add("a permission only means something inside an organization: " + entry);
        }
        List<String> objects = variables.stream().filter(variable -> !RouteEntry.ORGANIZATION_VARIABLES.contains(variable))
                .filter(variable -> !entry.sharedObjects().contains(variable)).toList();
        if ((entry.access() == RouteAccess.PUBLIC || entry.access() == RouteAccess.AUTHENTICATED) && !objects.isEmpty()) {
            problems.add("an object in the path outside an organization: nothing checks whose it is yet. Write that check in "
                    + "RouteChecks with this route, or mark it sharedObject() if it belongs to nobody: " + entry);
        }
        if (entry.access() == RouteAccess.ORGANIZATION && objects.size() > 1 && !RouteChecks.checksInnerObject(entry)) {
            problems.add("two nested objects: the check stops at the outer one and would not see the inner one. "
                    + "Write that check in RouteChecks with this route: " + entry);
        }
        if (variables.stream().filter(RouteEntry.ORGANIZATION_VARIABLES::contains).count() > 1) {
            problems.add("two organizations in one path: " + entry);
        }
        // M-02 catalog: the marker of a shared list is not a variable of the path
        if (!variables.containsAll(entry.sharedObjects().stream().filter(name -> !name.equals(RouteEntry.SHARED_LIST) && !name.equals(RouteEntry.READ_ONLY_POST) && !name.equals(RouteEntry.OWN_USAGE)).toList())) {
            problems.add("sharedObject() names a variable the path does not have: " + entry);
        }
        if (entry.request() == null) {
            problems.add("no valid request: " + entry);
        }
        return problems;
    }
}
