package kz.optibuy.architecture;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.type;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noCodeUnits;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noFields;

import java.util.Set;

import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Controller;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;

/**
 * The rules Spring Modulith does not cover. They take the packages as parameters so that
 * {@code ArchitectureRulesEffectivenessTests} can run the same rules on deliberately wrong code.
 */
final class ArchitectureRules {

    private ArchitectureRules() {
    }

    /**
     * Plain Java only ({@code A-3}). An allow list, because a list of forbidden things would miss
     * whatever nobody thought of. The solver library is Google OR-Tools ({@code D-35}). It sees direct
     * dependencies only: {@code Money} itself carries JPA and Jackson annotations.
     */
    static ArchRule enginePurity(String enginePackage, String solverPackage, String sharedPackage) {
        return classes().that().resideInAPackage(enginePackage + "..")
                .should().onlyDependOnClassesThat().resideInAnyPackage(
                        "java.lang..",
                        "java.util..",
                        "java.math..",
                        "java.time..",
                        "com.google.ortools..",
                        enginePackage + "..",
                        solverPackage,
                        sharedPackage + ".money..",
                        sharedPackage + ".measure..")
                .because("the solver is a pure function of its input (A-3)");
    }

    /** Plain Java and Jackson's annotations, its own package and the named classes. */
    static ArchRule plainValues(String valuesPackage, Class<?>... relatives) {
        DescribedPredicate<JavaClass> allowed = resideInAnyPackage("java..", valuesPackage, "com.fasterxml.jackson.annotation");
        for (Class<?> relative : relatives) {
            allowed = allowed.or(type(relative));
        }
        return classes().that().resideInAPackage(valuesPackage).should().onlyDependOnClassesThat(allowed);
    }

    /** A record or an enum has no way to hold a changing field by accident. */
    static ArchRule onlyRecordsAndEnums(String valuesPackage) {
        return classes().that().resideInAPackage(valuesPackage).and().doNotHaveSimpleName("package-info")
                .should(new ArchCondition<>("be a record or an enum") {
                    @Override
                    public void check(JavaClass item, ConditionEvents events) {
                        events.add(new SimpleConditionEvent(item, item.isEnum() || item.isRecord(), item.getName()));
                    }
                });
    }

    /** Money and quantities are never binary floating point. */
    static ArchRule noFloatingPointFields(String... packages) {
        return noFields().that().areDeclaredInClassesThat().resideInAnyPackage(packages)
                .should().haveRawType(double.class).orShould().haveRawType(float.class)
                .orShould().haveRawType(Double.class).orShould().haveRawType(Float.class);
    }

    /** Not even as an argument or a result, where a value would pass through one on its way in. */
    static ArchRule noFloatingPointSignatures(String... packages) {
        Set<String> floating = Set.of("double", "float", "java.lang.Double", "java.lang.Float");
        return noCodeUnits().that().areDeclaredInClassesThat().resideInAnyPackage(packages)
                .should(new ArchCondition<>("take or return floating point") {
                    @Override
                    public void check(JavaCodeUnit item, ConditionEvents events) {
                        boolean found = floating.contains(item.getRawReturnType().getName())
                                || item.getRawParameterTypes().stream().anyMatch(type -> floating.contains(type.getName()));
                        events.add(new SimpleConditionEvent(item, found, item.getFullName()));
                    }
                });
    }

    /** A controller that exists only under a profile or a property would not be there when the routes are compared. */
    static ArchRule noConditionalControllers(String root) {
        return noClasses().that().resideInAPackage(root).and().areMetaAnnotatedWith(Controller.class)
                .should().beMetaAnnotatedWith(Conditional.class).orShould().beAnnotatedWith(Conditional.class);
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
