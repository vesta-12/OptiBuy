package kz.optibuy.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.modulith.ApplicationModule;

/**
 * The declared module map. Spring Modulith compares code with {@code allowedDependencies}, but most
 * modules have no code yet, and it does not look for cycles in the declarations themselves. This
 * test pins the declarations to the architecture ({@code A-1}, {@code A-3}): widening a dependency
 * has to be a visible change here and in {@code docs/architecture/backend.md}.
 */
class ModuleMapTests {

    private static final Map<String, Set<String>> ALLOWED = allowed();

    private static Map<String, Set<String>> allowed() {
        Map<String, Set<String>> map = new LinkedHashMap<>();
        map.put("shared", Set.of());
        map.put("staff", Set.of("shared"));
        map.put("reference", Set.of("staff", "shared"));
        map.put("identity", Set.of("reference", "staff", "shared"));
        map.put("files", Set.of("identity", "shared"));
        map.put("supplier", Set.of("identity", "reference", "files", "staff", "shared"));
        map.put("delivery", Set.of("identity", "supplier", "reference", "shared"));
        map.put("catalog", Set.of("identity", "supplier", "delivery", "reference", "files", "staff", "relationships", "shared"));
        map.put("relationships", Set.of("identity", "supplier", "delivery", "reference", "shared"));
        map.put("optimization", Set.of("shared"));
        map.put("sourcing", Set.of("identity", "reference", "catalog", "shared")); // D-36
        map.put("procurement", Set.of("identity", "supplier", "catalog", "delivery", "relationships", "reference",
                "optimization", "shared"));
        // D-40: the top of the graph; nothing depends on it, it listens to events of catalog and procurement
        map.put("analytics", Set.of("identity", "supplier", "catalog", "procurement", "reference", "shared"));
        return map;
    }

    @Test
    void everyModuleDeclaresExactlyTheArchitecture() throws ClassNotFoundException {
        for (Map.Entry<String, Set<String>> module : ALLOWED.entrySet()) {
            String[] declared = Class.forName("kz.optibuy." + module.getKey() + ".package-info")
                    .getAnnotation(ApplicationModule.class).allowedDependencies();

            assertThat(declared).as(module.getKey()).containsExactlyInAnyOrderElementsOf(module.getValue());
        }
    }

    /** An open module escapes the cycle check and has no internal packages, so it has to stay the exception. */
    @Test
    void onlySharedIsOpen() throws ClassNotFoundException {
        for (String module : ALLOWED.keySet()) {
            ApplicationModule.Type type = Class.forName("kz.optibuy." + module + ".package-info")
                    .getAnnotation(ApplicationModule.class).type();

            assertThat(type).as(module).isEqualTo("shared".equals(module) ? ApplicationModule.Type.OPEN : ApplicationModule.Type.CLOSED);
        }
    }

    @Test
    void theDeclaredMapHasNoCycles() {
        for (String module : ALLOWED.keySet()) {
            assertThat(reachableFrom(module)).as(module).doesNotContain(module);
        }
    }

    @Test
    void procurementMayUseEverythingExceptFilesAndStaff() {
        Set<String> others = new HashSet<>(ALLOWED.keySet());
        others.removeAll(List.of("procurement", "files", "staff", "sourcing", "analytics"));

        assertThat(ALLOWED.get("procurement")).isEqualTo(others);
    }

    /** D-40: analytics listens to the events of the lower modules; none of them may ever depend on it. */
    @Test
    void nothingDependsOnAnalytics() {
        ALLOWED.forEach((module, dependencies) -> assertThat(dependencies).as(module).doesNotContain("analytics"));
        assertThat(ALLOWED.get("analytics")).doesNotContain("sourcing", "files", "staff", "delivery", "relationships", "optimization");
    }

    /** Implementing a contract of the lower module is allowed; the lower module can never reach back. */
    @ParameterizedTest(name = "{0}: owned by {1}, implemented by {2}")
    @CsvSource({
        "PurchaseFacts, relationships, procurement",
        "FileAccessPolicy, files, supplier",
        "FileAccessPolicy, files, catalog",
    })
    void theReverseDependenciesFollowTheMap(String contract, String owner, String implementer) {
        assertThat(ALLOWED.get(implementer)).contains(owner);
        assertThat(reachableFrom(owner)).doesNotContain(implementer);
    }

    private static Set<String> reachableFrom(String start) {
        Set<String> seen = new HashSet<>();
        Deque<String> queue = new ArrayDeque<>(ALLOWED.get(start));
        while (!queue.isEmpty()) {
            String next = queue.pop();
            if (seen.add(next)) {
                queue.addAll(ALLOWED.get(next));
            }
        }
        return seen;
    }
}
