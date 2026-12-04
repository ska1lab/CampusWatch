package com.campuswatch.server.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.campuswatch.framework.common.security.TokenDigester;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * End-to-end PostgreSQL + Flyway integration tests for S01 mock-account authentication,
 * revocable opaque Bearer sessions, campus scoping, and cross-role rejection.
 */
@AutoConfigureMockMvc
class AuthAndCampusIntegrationTest extends AbstractPostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void flywayV2MigratesIdentityTablesAndDualVsSingleAdminCampusScope() throws Exception {
        assertFlywayMigrationApplied("2");

        // Dual-campus admin sees both EAST and WEST
        String dualAdminToken = signInAndExtractToken("admin.all", "campuswatch-demo");
        assertSessionStoresDigestNotRawToken(dualAdminToken);

        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + dualAdminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("DUTY_ADMIN"))
                .andExpect(jsonPath("$.authorizedCampuses", hasSize(2)))
                .andExpect(jsonPath("$.authorizedCampuses[*].code", containsInAnyOrder("EAST", "WEST")));

        mockMvc.perform(get("/api/v1/campuses").header("Authorization", "Bearer " + dualAdminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scope").value("MANAGED"))
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[*].code", containsInAnyOrder("EAST", "WEST")));

        // Single-campus admin sees ONLY EAST
        String eastAdminToken = signInAndExtractToken("admin.east", "campuswatch-demo");
        mockMvc.perform(get("/api/v1/campuses").header("Authorization", "Bearer " + eastAdminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scope").value("MANAGED"))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].code").value("EAST"));
    }

    @Test
    void studentCanSelectCrossCampusLocationAndCrossRoleRequestsAreRejectedWith403() throws Exception {
        // Student based in EAST can choose WEST as reporting campus, but cannot query MANAGED scope
        String studentToken = signInAndExtractToken("student.east1", "campuswatch-demo");

        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("STUDENT_STAFF"))
                .andExpect(jsonPath("$.homeCampus.code").value("EAST"))
                .andExpect(jsonPath("$.authorizedCampuses", hasSize(0)))
                .andExpect(jsonPath("$.entries[*].code", hasItem("MOBILE_REPORT_CREATE")));

        mockMvc.perform(get("/api/v1/campuses").header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scope").value("REPORTING"))
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[*].code", containsInAnyOrder("EAST", "WEST")));

        mockMvc.perform(
                        get("/api/v1/campuses")
                                .param("scope", "MANAGED")
                                .header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        // Responder sees task entry, not report entry, and is rejected from MANAGED and REPORTING scopes
        String responderToken = signInAndExtractToken("responder.east1", "campuswatch-demo");

        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + responderToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("RESPONDER"))
                .andExpect(jsonPath("$.entries[*].code", hasItem("MOBILE_MY_TASKS")))
                .andExpect(jsonPath("$.entries[*].code", not(hasItem("MOBILE_REPORT_CREATE"))));

        mockMvc.perform(
                        get("/api/v1/campuses")
                                .param("scope", "MANAGED")
                                .header("Authorization", "Bearer " + responderToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(
                        get("/api/v1/campuses")
                                .param("scope", "REPORTING")
                                .header("Authorization", "Bearer " + responderToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void revokedSessionAndDisabledAccountReturn401OnMe() throws Exception {
        // 1. Repeatable logout revokes session -> subsequent /me returns 401
        String token = signInAndExtractToken("student.west1", "campuswatch-demo");

        mockMvc.perform(delete("/api/v1/auth/sessions/current").header("Authorization", "Bearer " + token))
                .andExpect(status().isNoContent());

        // Calling logout again with same token remains idempotent (204)
        mockMvc.perform(delete("/api/v1/auth/sessions/current").header("Authorization", "Bearer " + token))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        // 2. Disabled fixture account cannot sign in (403)
        mockMvc.perform(
                        post("/api/v1/auth/sessions")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"login\":\"student.disabled\",\"password\":\"campuswatch-demo\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));

        // 3. Disabling an active account immediately invalidates existing tokens (401)
        String activeToken = signInAndExtractToken("student.east2", "campuswatch-demo");
        try {
            mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + activeToken))
                    .andExpect(status().isOk());

            jdbcTemplate.update("UPDATE account SET active = FALSE WHERE login = 'student.east2'");

            mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + activeToken))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        } finally {
            jdbcTemplate.update("UPDATE account SET active = TRUE WHERE login = 'student.east2'");
        }
    }

    private String signInAndExtractToken(String login, String password) throws Exception {
        MvcResult result =
                mockMvc.perform(
                                post("/api/v1/auth/sessions")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                "{\"login\":\""
                                                        + login
                                                        + "\",\"password\":\""
                                                        + password
                                                        + "\"}"))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.tokenType").value("Bearer"))
                        .andReturn();
        JsonNode root = objectMapper.readTree(result.getResponse().getContentAsString());
        return root.path("accessToken").asText();
    }

    private void assertSessionStoresDigestNotRawToken(String rawToken) {
        String digest = TokenDigester.sha256Hex(rawToken);
        Integer digestCount =
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM auth_session WHERE token_digest = ?",
                        Integer.class,
                        digest);
        Integer rawCount =
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM auth_session WHERE token_digest = ?",
                        Integer.class,
                        rawToken);
        assertThat(digestCount).isEqualTo(1);
        assertThat(rawCount).isZero();
    }
}
