package com.campuswatch.module.identity;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.campuswatch.framework.common.error.BizException;
import com.campuswatch.framework.common.security.ActorRole;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.web.config.WebFrameworkAutoConfiguration;
import com.campuswatch.module.identity.controller.AuthController;
import com.campuswatch.module.identity.controller.CampusController;
import com.campuswatch.module.identity.controller.vo.ActorProfileResponse;
import com.campuswatch.module.identity.controller.vo.CampusListResponse;
import com.campuswatch.module.identity.controller.vo.CampusSummaryVO;
import com.campuswatch.module.identity.controller.vo.PortalEntryVO;
import com.campuswatch.module.identity.controller.vo.SignInResponse;
import com.campuswatch.module.identity.service.AuthSessionService;
import com.campuswatch.module.identity.service.CampusDirectoryService;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest({AuthController.class, CampusController.class})
@Import(WebFrameworkAutoConfiguration.class)
class AuthAndCampusControllerTest {

    private static final UUID EAST_ID = UUID.fromString("11111111-1111-4111-8111-000000000001");
    private static final UUID ACCOUNT_ID = UUID.fromString("22222222-2222-4222-8222-000000000001");
    private static final UUID SESSION_ID = UUID.fromString("33333333-3333-4333-8333-000000000001");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AuthSessionService authSessionService;

    @MockitoBean
    private CampusDirectoryService campusDirectoryService;

    @Test
    void signInReturns201WithOpaqueBearerToken() throws Exception {
        CampusSummaryVO east = new CampusSummaryVO(EAST_ID, "EAST", "东校区", "Asia/Shanghai", 1L);
        ActorProfileResponse profile =
                new ActorProfileResponse(
                        ACCOUNT_ID,
                        "admin.east",
                        "李华（东校区值班管理员）",
                        ActorRole.DUTY_ADMIN,
                        east,
                        List.of(east),
                        List.of(new PortalEntryVO("WEB_WORKBENCH", "值班工作台", "WEB", "/")),
                        "2026-12-05T00:00:00Z");
        when(authSessionService.signIn(any()))
                .thenReturn(
                        new SignInResponse(
                                SESSION_ID,
                                "Bearer",
                                "cw_token_abc",
                                "2026-12-05T00:00:00Z",
                                profile));

        mockMvc.perform(
                        post("/api/v1/auth/sessions")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"login\":\"admin.east\",\"password\":\"campuswatch-demo\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().exists("X-Trace-Id"))
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.accessToken").value("cw_token_abc"))
                .andExpect(jsonPath("$.actor.role").value("DUTY_ADMIN"))
                .andExpect(jsonPath("$.actor.authorizedCampuses[0].code").value("EAST"));
    }

    @Test
    void signInWithBlankFieldsReturns422ErrorEnvelope() throws Exception {
        mockMvc.perform(
                        post("/api/v1/auth/sessions")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"login\":\"\",\"password\":\"\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }

    @Test
    void meWithoutBearerTokenReturns401ErrorEnvelope() throws Exception {
        mockMvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().exists("X-Trace-Id"))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }

    @Test
    void meWithValidBearerTokenReturnsProfile() throws Exception {
        AuthenticatedActor actor =
                new AuthenticatedActor(
                        ACCOUNT_ID,
                        "student.east1",
                        "陈晨（东校区学生）",
                        ActorRole.STUDENT_STAFF,
                        EAST_ID,
                        Set.of(),
                        SESSION_ID,
                        Instant.parse("2026-12-05T00:00:00Z"));
        CampusSummaryVO east = new CampusSummaryVO(EAST_ID, "EAST", "东校区", "Asia/Shanghai", 1L);
        when(authSessionService.authenticate("cw_valid")).thenReturn(Optional.of(actor));
        when(authSessionService.getCurrentProfile(actor))
                .thenReturn(
                        new ActorProfileResponse(
                                ACCOUNT_ID,
                                "student.east1",
                                "陈晨（东校区学生）",
                                ActorRole.STUDENT_STAFF,
                                east,
                                List.of(),
                                List.of(
                                        new PortalEntryVO(
                                                "MOBILE_REPORT_CREATE",
                                                "安全上报",
                                                "MOBILE",
                                                "/pages/report/index")),
                                "2026-12-05T00:00:00Z"));

        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer cw_valid"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("STUDENT_STAFF"))
                .andExpect(jsonPath("$.entries[0].code").value("MOBILE_REPORT_CREATE"));
    }

    @Test
    void signOutReturns204NoContent() throws Exception {
        doNothing().when(authSessionService).revokeCurrentSession(Optional.of("cw_valid"));

        mockMvc.perform(
                        delete("/api/v1/auth/sessions/current")
                                .header("Authorization", "Bearer cw_valid"))
                .andExpect(status().isNoContent());
    }

    @Test
    void campusesReturns200Or403BasedOnRoleScope() throws Exception {
        AuthenticatedActor student =
                new AuthenticatedActor(
                        ACCOUNT_ID,
                        "student.east1",
                        "陈晨",
                        ActorRole.STUDENT_STAFF,
                        EAST_ID,
                        Set.of(),
                        SESSION_ID,
                        Instant.parse("2026-12-05T00:00:00Z"));
        when(authSessionService.authenticate("cw_student")).thenReturn(Optional.of(student));
        when(campusDirectoryService.listCampuses(student, "MANAGED"))
                .thenThrow(BizException.forbidden("当前角色无权查询管理校区范围"));
        when(campusDirectoryService.listCampuses(student, "REPORTING"))
                .thenReturn(
                        new CampusListResponse(
                                "REPORTING",
                                List.of(
                                        new CampusSummaryVO(
                                                EAST_ID, "EAST", "东校区", "Asia/Shanghai", 1L))));

        mockMvc.perform(
                        get("/api/v1/campuses")
                                .param("scope", "MANAGED")
                                .header("Authorization", "Bearer cw_student"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(
                        get("/api/v1/campuses")
                                .param("scope", "REPORTING")
                                .header("Authorization", "Bearer cw_student"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scope").value("REPORTING"))
                .andExpect(jsonPath("$.items[0].code").value("EAST"));
    }
}
