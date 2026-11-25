package kz.optibuy.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

import kz.optibuy.shared.i18n.ApiLanguages;
import kz.optibuy.shared.money.DecimalText;
import kz.optibuy.shared.api.InvalidValueException;
import kz.optibuy.shared.money.Money;

/**
 * The rules applied to the production code.
 * <p>
 * {@code optimization.engine} holds only its generated {@code package-info} until {@code B2-02}, so
 * the engine rule has nothing real to inspect there yet. {@code ArchitectureRulesEffectivenessTests}
 * shows that the rule works; here it starts to bite as soon as the first class appears. The same goes
 * for the rule on {@code optimization}.
 */
class ArchitectureRulesTests {

    private static final JavaClasses PRODUCTION = new ClassFileImporter()
            .withImportOption(new ImportOption.DoNotIncludeTests())
            .importPackages("kz.optibuy");

    private static final String[] APPLICATION_MODULES_EXCEPT_OPTIMIZATION = {
        "kz.optibuy.identity..", "kz.optibuy.reference..", "kz.optibuy.files..", "kz.optibuy.supplier..",
        "kz.optibuy.delivery..", "kz.optibuy.catalog..", "kz.optibuy.relationships..", "kz.optibuy.procurement..",
        "kz.optibuy.sourcing..", "kz.optibuy.analytics.."
    };

    @Test
    void theImportSeesTheProductionClassesTheRulesAreAbout() {
        assertThat(PRODUCTION.stream().map(JavaClass::getName))
                .contains("kz.optibuy.shared.money.Money",
                        "kz.optibuy.shared.security.SecurityConfig",
                        "kz.optibuy.identity.OrganizationAccess",
                        "kz.optibuy.optimization.package-info",
                        "kz.optibuy.optimization.engine.package-info");
    }

    @Test
    void sharedDependsOnNoApplicationModule() {
        ArchitectureRules.mustNotDependOn("kz.optibuy.shared..",
                "kz.optibuy.identity..", "kz.optibuy.reference..", "kz.optibuy.files..", "kz.optibuy.supplier..",
                "kz.optibuy.delivery..", "kz.optibuy.catalog..", "kz.optibuy.relationships..",
                "kz.optibuy.optimization..", "kz.optibuy.procurement..", "kz.optibuy.sourcing..", "kz.optibuy.analytics..")
                .check(PRODUCTION);
    }

    /** Values anyone can use, including the solver. Direct dependencies only: Money itself carries JPA annotations. */
    @Test
    void sharedMeasureDependsOnPlainJavaAndItsOwnRelatives() {
        ArchitectureRules.plainValues("kz.optibuy.shared.measure", Money.class, DecimalText.class, InvalidValueException.class, ApiLanguages.class)
                .check(PRODUCTION);
    }

    @Test
    void sharedMeasureHoldsOnlyImmutableValues() {
        assertThat(PRODUCTION.stream().filter(c -> c.getPackageName().equals("kz.optibuy.shared.measure")).map(JavaClass::getSimpleName))
                .contains("MeasureUnit", "Quantity", "PackKind", "PackSpec", "Price", "PriceBasis", "Tri", "DataSource", "LocalizedText");
        ArchitectureRules.onlyRecordsAndEnums("kz.optibuy.shared.measure").check(PRODUCTION);
    }

    @Test
    void noControllerDependsOnAProfileOrAProperty() {
        ArchitectureRules.noConditionalControllers("kz.optibuy..").check(PRODUCTION);
    }

    @Test
    void noFloatingPointInMoneyAndMeasure() {
        ArchitectureRules.noFloatingPointFields("kz.optibuy.shared.measure", "kz.optibuy.shared.money").check(PRODUCTION);
        ArchitectureRules.noFloatingPointSignatures("kz.optibuy.shared.measure", "kz.optibuy.shared.money").check(PRODUCTION);
    }

    @Test
    void optimizationDependsOnNoApplicationModuleExceptShared() {
        ArchitectureRules.mustNotDependOn("kz.optibuy.optimization..", APPLICATION_MODULES_EXCEPT_OPTIMIZATION)
                .check(PRODUCTION);
    }

    @Test
    void theSolverEngineIsPlainJava() {
        ArchitectureRules.enginePurity("kz.optibuy.optimization.engine", "kz.optibuy.optimization", "kz.optibuy.shared")
                .check(PRODUCTION);
    }

    @Test
    void nothingUsesLazyToHideACycle() {
        ArchitectureRules.noLazy("kz.optibuy..").check(PRODUCTION);
    }
}
