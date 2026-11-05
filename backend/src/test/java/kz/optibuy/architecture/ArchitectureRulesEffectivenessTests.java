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

import archfixture.beans.SetterCycleA;
import archfixture.beans.SetterCycleB;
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
    @ValueSource(strings = {"spring", "springdata", "jpa", "hibernate", "jdbc", "http", "httpclient", "appmodule", "sharedapi"})
    void theEngineRuleCatches(String violation) {
        assertThat(engineRuleFindsViolationIn("archfixture.engine." + violation)).as(violation).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"pure", "sharedmoney"})
    void theEngineRuleAccepts(String allowed) {
        assertThat(engineRuleFindsViolationIn("archfixture.engine." + allowed)).as(allowed).isFalse();
    }

    @Test
    void aConditionalControllerIsCaught() {
        assertThat(ArchitectureRules.noConditionalControllers("archfixture.controllers.conditional..")
                .evaluate(classesIn("archfixture.controllers.conditional")).hasViolation()).isTrue();
        assertThat(ArchitectureRules.noConditionalControllers("archfixture.controllers.plain..")
                .evaluate(classesIn("archfixture.controllers.plain")).hasViolation()).isFalse();
    }

    @Test
    void theRulesForValueTypesAcceptARecordOfExactValues() {
        JavaClasses good = classesIn("archfixture.values.good");

        assertThat(ArchitectureRules.plainValues("archfixture.values.good").evaluate(good).hasViolation()).isFalse();
        assertThat(ArchitectureRules.onlyRecordsAndEnums("archfixture.values.good").evaluate(good).hasViolation()).isFalse();
        assertThat(ArchitectureRules.noFloatingPointFields("archfixture.values.good").evaluate(good).hasViolation()).isFalse();
        assertThat(ArchitectureRules.noFloatingPointSignatures("archfixture.values.good").evaluate(good).hasViolation()).isFalse();
    }

    @Test
    void theRulesForValueTypesCatchWhatTheyAreFor() {
        assertThat(ArchitectureRules.plainValues("archfixture.values.framework")
                .evaluate(classesIn("archfixture.values.framework")).hasViolation()).isTrue();
        assertThat(ArchitectureRules.onlyRecordsAndEnums("archfixture.values.mutable")
                .evaluate(classesIn("archfixture.values.mutable")).hasViolation()).isTrue();
        assertThat(ArchitectureRules.noFloatingPointFields("archfixture.values.floatfield")
                .evaluate(classesIn("archfixture.values.floatfield")).hasViolation()).isTrue();
        assertThat(ArchitectureRules.noFloatingPointSignatures("archfixture.values.floatsignature")
                .evaluate(classesIn("archfixture.values.floatsignature")).hasViolation()).isTrue();
    }

    @Test
    void theEngineMayUseTheSolverBasePackageButNotItsSubPackages() {
        JavaClasses solver = classesIn("archfixture.solver");

        assertThat(ArchitectureRules.enginePurity("archfixture.solver.engine", "archfixture.solver", "kz.optibuy.shared")
                .evaluate(solver).hasViolation()).isFalse();
        assertThat(ArchitectureRules.enginePurity("archfixture.solver.leakyengine", "archfixture.solver", "kz.optibuy.shared")
                .evaluate(solver).hasViolation()).isTrue();
    }

    // ---------------------------------------------------------------- Spring Modulith

    @Test
    void modulithCatchesACycle() {
        assertThat(violationsOf(archfixture.modulith.cycle.App.class).getMessages())
                .anyMatch(message -> message.contains("Cycle detected"));
    }

    @Test
    void modulithCatchesADependencyTheModuleDidNotDeclare() {
        assertThat(violationsOf(archfixture.modulith.forbidden.App.class).getMessages())
                .anyMatch(message -> message.contains("Allowed targets"));
    }

    @Test
    void modulithCatchesAccessToAnInternalPackage() {
        assertThat(violationsOf(archfixture.modulith.internal.App.class).getMessages())
                .anyMatch(message -> message.contains("non-exposed type"));
    }

    @Test
    void anOpenModuleLikeSharedIsStillCheckedForWhatItDependsOn() {
        assertThat(violationsOf(archfixture.modulith.open.App.class).getMessages())
                .anyMatch(message -> message.contains("Allowed targets"));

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

    /** The flag matters for cycles through setters and fields: constructors fail either way. */
    @Test
    void forbiddingCircularReferencesIsWhatStopsASetterCycle() {
        try (AnnotationConfigApplicationContext context = strictContext()) {
            context.register(SetterCycleA.class, SetterCycleB.class);

            assertThatThrownBy(context::refresh).hasRootCauseInstanceOf(BeanCurrentlyInCreationException.class);
        }
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.setAllowCircularReferences(true);
            context.register(SetterCycleA.class, SetterCycleB.class);
            context.refresh();

            assertThat(context.getBean(SetterCycleA.class).b).isNotNull();
        }
    }

    // ---------------------------------------------------------------- helpers

    private static boolean engineRuleFindsViolationIn(String engine) {
        return ArchitectureRules.enginePurity(engine, engine, "kz.optibuy.shared").evaluate(classesIn(engine)).hasViolation();
    }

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
