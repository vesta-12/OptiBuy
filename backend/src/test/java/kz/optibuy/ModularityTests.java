package kz.optibuy;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

/**
 * Fails the build when a module reaches into another module's internals (its {@code api},
 * {@code service} or {@code persistence} sub-packages, repositories, entities), when modules form a
 * cycle, or when a module depends on something its {@code package-info.java} does not allow.
 */
class ModularityTests {

    private static final ApplicationModules MODULES = ApplicationModules.of(OptiBuyApplication.class);

    @Test
    void moduleStructureIsValid() {
        MODULES.verify();
    }

    @Test
    void theExpectedModulesExist() {
        List<String> names = MODULES.stream().map(module -> module.getIdentifier().toString()).toList();

        assertThat(names).containsExactlyInAnyOrder(
                "shared", "staff", "reference", "identity", "files", "supplier", "delivery", "catalog", "relationships",
                "optimization", "procurement", "sourcing", "analytics");
    }
}
