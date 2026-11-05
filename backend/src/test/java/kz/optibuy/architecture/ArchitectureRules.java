package kz.optibuy.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.lang.ArchRule;

/**
 * The rules Spring Modulith does not cover. They take the packages as parameters so that
 * {@code ArchitectureRulesEffectivenessTests} can run the same rules on deliberately wrong code.
 */
final class ArchitectureRules {

    private ArchitectureRules() {
    }

    /**
     * Plain Java only ({@code A-3}). An allow list, because a list of forbidden things would miss
     * whatever nobody thought of. A solver library joins it when {@code D-05} chooses one. It sees direct
     * dependencies only: {@code Money} itself carries JPA and Jackson annotations.
     */
    static ArchRule enginePurity(String enginePackage, String solverPackage, String sharedPackage) {
        return classes().that().resideInAPackage(enginePackage + "..")
                .should().onlyDependOnClassesThat().resideInAnyPackage(
                        "java.lang..",
                        "java.util..",
                        "java.math..",
                        "java.time..",
                        enginePackage + "..",
                        solverPackage,
                        sharedPackage + ".money..",
                        sharedPackage + ".measure..")
                .because("the solver is a pure function of its input (A-3)");
    }

    /** {@code from} must not use any of {@code forbidden}. */
    static ArchRule mustNotDependOn(String from, String... forbidden) {
        return noClasses().that().resideInAPackage(from)
                .should().dependOnClassesThat().resideInAnyPackage(forbidden);
    }

    /**
     * {@code @Lazy} is how a cycle between beans gets hidden instead of fixed. A use with a real reason
     * is added here as a named exception, so that it is a visible decision.
     */
    static ArchRule noLazy(String root) {
        return noClasses().that().resideInAPackage(root)
                .should().dependOnClassesThat()
                .haveFullyQualifiedName("org.springframework.context.annotation.Lazy");
    }
}
