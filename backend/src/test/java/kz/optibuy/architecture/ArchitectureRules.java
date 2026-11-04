package kz.optibuy.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.lang.ArchRule;

/**
 * The rules Spring Modulith does not cover. They take the packages as parameters so that
 * {@code ArchitectureRulesEffectivenessTests} can run the same rules on deliberately wrong code.
 */
final class ArchitectureRules {

    private ArchitectureRules() {
    }

    /** Plain Java only: what the solver algorithm may not touch ({@code A-3}). */
    static ArchRule enginePurity(String enginePackage, String moduleRoot) {
        return noClasses().that().resideInAPackage(enginePackage + "..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework..",
                        "jakarta.persistence..",
                        "jakarta.transaction..",
                        "jakarta.servlet..",
                        "org.hibernate..",
                        "java.sql..",
                        "javax.sql..",
                        "org.postgresql..",
                        "org.flywaydb..",
                        "com.zaxxer..",
                        moduleRoot + ".identity..",
                        moduleRoot + ".reference..",
                        moduleRoot + ".files..",
                        moduleRoot + ".supplier..",
                        moduleRoot + ".delivery..",
                        moduleRoot + ".catalog..",
                        moduleRoot + ".relationships..",
                        moduleRoot + ".procurement..",
                        moduleRoot + ".shared.api..",
                        moduleRoot + ".shared.security..")
                .because("the solver is a pure function of its input (A-3)");
    }

    /** {@code from} must not use any of {@code forbidden}. */
    static ArchRule mustNotDependOn(String from, String... forbidden) {
        return noClasses().that().resideInAPackage(from)
                .should().dependOnClassesThat().resideInAnyPackage(forbidden);
    }

    /** {@code @Lazy} is how a cycle between beans gets hidden instead of fixed. */
    static ArchRule noLazy(String root) {
        return noClasses().that().resideInAPackage(root)
                .should().dependOnClassesThat()
                .haveFullyQualifiedName("org.springframework.context.annotation.Lazy");
    }
}
