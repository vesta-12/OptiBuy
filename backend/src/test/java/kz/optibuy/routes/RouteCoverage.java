package kz.optibuy.routes;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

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

    private RouteCoverage() {
    }

    public record Discovery(Set<RouteKey> routes, List<String> problems) {
    }

    /** Everything in the given mappings, with every pattern and method on its own. */
    public static Discovery discover(Collection<RequestMappingHandlerMapping> mappings) {
        Set<RouteKey> routes = new HashSet<>();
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
                        problems.add("two mappings could share this path by params or headers, which the registry cannot tell apart: " + pattern);
                    }
                    for (RequestMethod method : methods) {
                        routes.add(new RouteKey(HttpMethod.valueOf(method.name()), pattern));
                    }
                }
            }
        }
        return new Discovery(routes, problems);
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
        if (!template.startsWith("/api/")) {
            problems.add("outside /api, where the security rules say deny: " + entry);
        }
        if (template.startsWith("/api/admin") && entry.access() != RouteAccess.STAFF) {
            problems.add("/api/admin is for staff only: " + entry + " is " + entry.access());
        }
        if (entry.access() == RouteAccess.STAFF && !template.startsWith("/api/admin")) {
            problems.add("staff routes live under /api/admin: " + entry);
        }
        boolean inOrganization = template.matches(".*\\{org(anization)?Id\\}.*");
        if (inOrganization && entry.access() != RouteAccess.ORGANIZATION) {
            problems.add("has the organization in its path, so it must be ORGANIZATION: " + entry + " is " + entry.access());
        }
        if (entry.access() == RouteAccess.ORGANIZATION && !inOrganization) {
            problems.add("ORGANIZATION without the organization in its path: " + entry);
        }
        if (entry.access() == RouteAccess.ORGANIZATION && entry.permission() == null) {
            problems.add("ORGANIZATION without a permission: " + entry);
        }
        if (entry.access() != RouteAccess.ORGANIZATION && entry.permission() != null) {
            problems.add("a permission only means something inside an organization: " + entry);
        }
        if (entry.request() == null) {
            problems.add("no valid request: " + entry);
        }
        if (template.matches(".*\\{(?!org(anization)?Id\\})[^}]*Id\\}.*") && entry.access() == RouteAccess.ORGANIZATION
                && entry.foreignObject() == null) {
            problems.add("has a nested object, so it needs a foreign-object request for the IDOR check: " + entry);
        }
        return problems;
    }
}
