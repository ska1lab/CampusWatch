package com.campuswatch.server.architecture;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.campuswatch.module.assistance.fixtures.BadAssistanceService;
import com.campuswatch.module.incident.dal.fixtures.FakeIncidentMapper;
import com.campuswatch.module.infra.dal.health.DatabaseHealthProbe;
import com.campuswatch.server.architecture.fixtures.controller.BadAiController;
import com.campuswatch.server.architecture.fixtures.controller.BadDalController;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;

/**
 * Negative verification proving ArchUnit rules fail explicitly when architectural boundaries are violated.
 */
class ArchitectureRulesNegativeTest {

    @Test
    void failsWhenControllerDirectlyAccessesDal() {
        JavaClasses classes =
                new ClassFileImporter().importClasses(BadDalController.class, DatabaseHealthProbe.class);

        assertThatThrownBy(() -> ArchitectureRules.CONTROLLERS_MUST_NOT_ACCESS_DAL.check(classes))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("BadDalController")
                .hasMessageContaining("DatabaseHealthProbe");
    }

    @Test
    void failsWhenControllerDirectlyAccessesSpringAi() {
        JavaClasses classes =
                new ClassFileImporter().importClasses(BadAiController.class, ChatModel.class);

        assertThatThrownBy(() -> ArchitectureRules.CONTROLLERS_MUST_NOT_ACCESS_AI.check(classes))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("BadAiController")
                .hasMessageContaining("ChatModel");
    }

    @Test
    void failsWhenAssistancePackageDirectlyAccessesBusinessMapper() {
        JavaClasses classes =
                new ClassFileImporter().importClasses(BadAssistanceService.class, FakeIncidentMapper.class);

        assertThatThrownBy(
                        () -> ArchitectureRules.ASSISTANCE_MUST_NOT_DIRECTLY_ACCESS_BUSINESS_DAL.check(classes))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("BadAssistanceService")
                .hasMessageContaining("FakeIncidentMapper");
    }
}
