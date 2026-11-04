package kz.optibuy.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

/**
 * The rules applied to the production code.
 * <p>
 * {@code optimization.engine} has no classes yet, so the engine rule has nothing to inspect there
 * until {@code B2-02}. {@code ArchitectureRulesEffectivenessTests} shows that the rule works; here it
 * starts to bite as soon as the first class appears. Everything else inspects real classes today.
 */
class ArchitectureRulesTests {

    private static final JavaClasses PRODUCTION = new ClassFileImporter()
            .withImportOption(new ImportOption.DoNotIncludeTests())
            .importPackages("kz.optibuy");

    private static final String[] APPLICATION_MODULES_EXCEPT_OPTIMIZATION = {
        "kz.optibuy.identity..", "kz.optibuy.reference..", "kz.optibuy.files..", "kz.optibuy.supplier..",
        "kz.optibuy.delivery..", "kz.optibuy.catalog..", "kz.optibuy.relationships..", "kz.optibuy.procurement.."
    };

    @Test
    void theImportSeesTheProductionClassesTheRulesAreAbout() {
        assertThat(PRODUCTION.stream().map(JavaClass::getName))
                .contains("kz.optibuy.shared.money.Money",
                        "kz.optibuy.shared.security.SecurityConfig",
                        "kz.optibuy.identity.OrganizationAccess",
                        "kz.optibuy.optimization.package-info")
                .noneMatch(name -> name.startsWith("archfixture"));
    }

    @Test
    void sharedDependsOnNoApplicationModule() {
        ArchitectureRules.mustNotDependOn("kz.optibuy.shared..",
                "kz.optibuy.identity..", "kz.optibuy.reference..", "kz.optibuy.files..", "kz.optibuy.supplier..",
                "kz.optibuy.delivery..", "kz.optibuy.catalog..", "kz.optibuy.relationships..",
                "kz.optibuy.optimization..", "kz.optibuy.procurement..")
                .check(PRODUCTION);
    }

    @Test
    void optimizationDependsOnNoApplicationModuleExceptShared() {
        ArchitectureRules.mustNotDependOn("kz.optibuy.optimization..", APPLICATION_MODULES_EXCEPT_OPTIMIZATION)
                .check(PRODUCTION);
    }

    @Test
    void theSolverEngineIsPlainJava() {
        // allowEmptyShould: see the class comment.
        ArchitectureRules.enginePurity("kz.optibuy.optimization.engine", "kz.optibuy")
                .allowEmptyShould(true)
                .check(PRODUCTION);
    }

    @Test
    void nothingUsesLazyToHideACycle() {
        ArchitectureRules.noLazy("kz.optibuy..").check(PRODUCTION);
    }
}
