package com.campuswatch.server.integration;

import com.campuswatch.server.BackendApplication;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.junit.jupiter.api.Tag;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * Meta-annotation for integration tests requiring a real PostgreSQL + pgvector instance.
 * Excluded from offline unit-test runs via {@code -DexcludedGroups=llm-eval,integration}
 * and executed in CI against the {@code pgvector/pgvector:pg16} service container.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Tag("integration")
@SpringBootTest(classes = BackendApplication.class)
public @interface IntegrationTest {}
