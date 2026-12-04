package com.campuswatch.server.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import com.campuswatch.module.infra.controller.health.HealthController;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

/**
 * Verifies all production classes under {@code com.campuswatch} obey architectural boundaries.
 */
class ArchitectureGuardTest {

    private final JavaClasses productionClasses =
            new ClassFileImporter()
                    .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                    .importPackages("com.campuswatch");

    @Test
    void productionClassesIncludeHealthController() {
        assertThat(productionClasses.contain(HealthController.class)).isTrue();
    }

    @Test
    void controllersMustNotAccessDal() {
        ArchitectureRules.CONTROLLERS_MUST_NOT_ACCESS_DAL.check(productionClasses);
    }

    @Test
    void controllersMustNotAccessSpringAi() {
        ArchitectureRules.CONTROLLERS_MUST_NOT_ACCESS_AI.check(productionClasses);
    }

    @Test
    void assistancePackageMustNotDirectlyAccessBusinessDalOrMappers() {
        ArchitectureRules.ASSISTANCE_MUST_NOT_DIRECTLY_ACCESS_BUSINESS_DAL.check(productionClasses);
    }

    @Test
    void dalMustNotDependOnServiceOrController() {
        ArchitectureRules.DAL_MUST_NOT_DEPEND_ON_SERVICE_OR_CONTROLLER.check(productionClasses);
    }

    @Test
    void frameworkMustNotDependOnModulesOrServer() {
        ArchitectureRules.FRAMEWORK_MUST_NOT_DEPEND_ON_MODULES_OR_SERVER.check(productionClasses);
    }

    @Test
    void modulesMustNotDependOnServer() {
        ArchitectureRules.MODULES_MUST_NOT_DEPEND_ON_SERVER.check(productionClasses);
    }
}
