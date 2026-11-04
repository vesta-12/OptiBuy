package kz.optibuy.architecture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.BeanCurrentlyInCreationException;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.modulith.core.Violations;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;

import archfixture.modulith.reverse.lower.Facade;
import archfixture.modulith.reverse.lower.ReadService;
import archfixture.modulith.reverse.upper.Adapter;
import archfixture.modulith.reverse.upper.CyclicAdapter;

/**
 * Most modules are empty today, so a green {@code ModularityTests} alone would prove little. These
 * tests run the same checks on the deliberately wrong code in {@code archfixture} and require them to
 * fail, which shows they will catch the real thing once the modules fill up.
 */
class ArchitectureRulesEffectivenessTests {

    // ---------------------------------------------------------------- the solver engine rule

    @ParameterizedTest
    @ValueSource(strings = {"spring", "springdata", "jpa", "hibernate", "jdbc", "http", "appmodule", "sharedapi"})
    void theEngineRuleCatches(String violation) {
        String engine = "archfixture.engine." + violation;

        assertThat(ArchitectureRules.enginePurity(engine, "kz.optibuy").evaluate(classesIn(engine)).hasViolation())
                .as(violation).isTrue();
    }

    @Test
    void theEngineRuleAcceptsPlainJava() {
        String engine = "archfixture.engine.pure";

        assertThat(ArchitectureRules.enginePurity(engine, "kz.optibuy").evaluate(classesIn(engine)).hasViolation())
                .isFalse();
    }

    // ---------------------------------------------------------------- Spring Modulith

    @Test
    void modulithCatchesACycle() {
        assertThat(violationsOf(archfixture.modulith.cycle.App.class).getMessages())
                .anyMatch(message -> message.contains("Cycle detected"));
    }

    @Test
    void modulithCatchesADependencyTheModuleDidNotDeclare() {
        assertThat(violationsOf(archfixture.modulith.forbidden.App.class).hasViolations()).isTrue();
    }

    @Test
    void modulithCatchesAccessToAnInternalPackage() {
        assertThat(violationsOf(archfixture.modulith.internal.App.class).getMessages())
                .anyMatch(message -> message.contains("non-exposed type"));
    }

    @Test
    void anOpenModuleLikeSharedIsStillCheckedForWhatItDependsOn() {
        assertThat(violationsOf(archfixture.modulith.open.App.class).hasViolations()).isTrue();

        assertThat(ArchitectureRules.mustNotDependOn("archfixture.modulith.open.common..",
                "archfixture.modulith.open.business..")
                .evaluate(classesIn("archfixture.modulith.open")).hasViolation()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"archfixture.lazy.ctor", "archfixture.lazy.type"})
    void theLazyRuleCatches(String root) {
        assertThat(ArchitectureRules.noLazy(root + "..").evaluate(classesIn(root)).hasViolation()).isTrue();
    }

    // ---------------------------------------------------------------- the reverse dependency pattern

    @Test
    void theReversePatternIsNoCycleBetweenModules() {
        assertThat(violationsOf(archfixture.modulith.reverse.App.class).hasViolations()).isFalse();
    }

    @Test
    void anAdapterOnANarrowServiceIsNoCycleBetweenBeans() {
        try (AnnotationConfigApplicationContext context = strictContext()) {
            context.register(ReadService.class, Facade.class, Adapter.class);
            context.refresh();

            assertThat(context.getBean(Facade.class).lookup).isInstanceOf(Adapter.class);
        }
    }

    /** The same module graph as above: only the bean check can see this one. */
    @Test
    void anAdapterOnTheCallingFacadeIsACycleBetweenBeans() {
        try (AnnotationConfigApplicationContext context = strictContext()) {
            context.register(Facade.class, CyclicAdapter.class);

            assertThatThrownBy(context::refresh).hasRootCauseInstanceOf(BeanCurrentlyInCreationException.class);
        }
    }

    // ---------------------------------------------------------------- helpers

    private static AnnotationConfigApplicationContext strictContext() {
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        context.setAllowCircularReferences(false);
        return context;
    }

    private static JavaClasses classesIn(String root) {
        return new ClassFileImporter().importPackages(root);
    }

    /** The fixtures live in test sources, which the default import of Modulith leaves out. */
    private static Violations violationsOf(Class<?> application) {
        return ApplicationModules.of(application, location -> true).detectViolations();
    }
}
