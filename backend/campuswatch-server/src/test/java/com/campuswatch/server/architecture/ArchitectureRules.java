package com.campuswatch.server.architecture;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.assignableTo;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.simpleNameEndingWith;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tngtech.archunit.lang.ArchRule;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RestController;

/**
 * Architectural boundary rules enforced across all CampusWatch backend modules.
 */
public final class ArchitectureRules {

    private ArchitectureRules() {}

    public static final ArchRule CONTROLLERS_MUST_NOT_ACCESS_DAL =
            noClasses()
                    .that()
                    .resideInAPackage("..controller..")
                    .or()
                    .areAnnotatedWith(RestController.class)
                    .or()
                    .areAnnotatedWith(Controller.class)
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage(
                            "..dal..",
                            "javax.sql..",
                            "org.springframework.jdbc..",
                            "com.baomidou.mybatisplus.core.mapper..")
                    .because("Controllers must delegate persistence to service layers instead of accessing dal/JDBC/mappers directly");

    public static final ArchRule CONTROLLERS_MUST_NOT_ACCESS_AI =
            noClasses()
                    .that()
                    .resideInAPackage("..controller..")
                    .or()
                    .areAnnotatedWith(RestController.class)
                    .or()
                    .areAnnotatedWith(Controller.class)
                    .should()
                    .dependOnClassesThat()
                    .resideInAPackage("org.springframework.ai..")
                    .because("Controllers must not assemble prompts or invoke Spring AI clients directly");

    public static final ArchRule ASSISTANCE_MUST_NOT_DIRECTLY_ACCESS_BUSINESS_DAL =
            noClasses()
                    .that()
                    .resideInAPackage("com.campuswatch.module.assistance..")
                    .should()
                    .dependOnClassesThat(
                            resideInAnyPackage(
                                            "com.campuswatch.module.identity.dal..",
                                            "com.campuswatch.module.notice.dal..",
                                            "com.campuswatch.module.incident.dal..",
                                            "com.campuswatch.module.knowledge.dal..",
                                            "com.campuswatch.module.tracking.dal..",
                                            "com.campuswatch.module.infra.dal..",
                                            "javax.sql..",
                                            "org.springframework.jdbc..")
                                    .or(resideOutsideOfPackage("com.campuswatch.module.assistance..")
                                            .and(simpleNameEndingWith("Mapper")
                                                    .or(assignableTo(BaseMapper.class)))))
                    .allowEmptyShould(true)
                    .because("Agent assistance package may only read/invoke other domains via application services, never write business tables directly");

    public static final ArchRule DAL_MUST_NOT_DEPEND_ON_SERVICE_OR_CONTROLLER =
            noClasses()
                    .that()
                    .resideInAPackage("..dal..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage("..service..", "..controller..")
                    .because("Persistence layer must not depend upward on service or controller layers");

    public static final ArchRule FRAMEWORK_MUST_NOT_DEPEND_ON_MODULES_OR_SERVER =
            noClasses()
                    .that()
                    .resideInAPackage("com.campuswatch.framework..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAnyPackage("com.campuswatch.module..", "com.campuswatch.server..")
                    .because("Framework layer must remain independent of business modules and server host");

    public static final ArchRule MODULES_MUST_NOT_DEPEND_ON_SERVER =
            noClasses()
                    .that()
                    .resideInAPackage("com.campuswatch.module..")
                    .should()
                    .dependOnClassesThat()
                    .resideInAPackage("com.campuswatch.server..")
                    .because("Business modules must not depend on the executable server host");
}
