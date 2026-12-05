package com.campuswatch.module.incident;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.campuswatch.framework.common.error.BizException;
import com.campuswatch.framework.common.error.ErrorCode;
import com.campuswatch.framework.common.security.ActorRole;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.web.config.WebFrameworkAutoConfiguration;
import com.campuswatch.framework.web.security.SessionAuthenticator;
import com.campuswatch.module.incident.controller.IncidentController;
import com.campuswatch.module.incident.controller.TaskController;
import com.campuswatch.module.incident.controller.vo.ExecuteTaskDispatchResponse;
import com.campuswatch.module.incident.controller.vo.TaskBasisCitationVO;
import com.campuswatch.module.incident.controller.vo.TaskDetailResponse;
import com.campuswatch.module.incident.controller.vo.TaskIncidentSummaryVO;
import com.campuswatch.module.incident.controller.vo.TaskListResponse;
import com.campuswatch.module.incident.controller.vo.TaskSummaryVO;
import com.campuswatch.module.incident.service.IncidentService;
import com.campuswatch.module.incident.service.TaskDispatchService;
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

@WebMvcTest({IncidentController.class, TaskController.class})
@Import(WebFrameworkAutoConfiguration.class)
class TaskDispatchControllerTest {

    private static final UUID EAST_ID = UUID.fromString("11111111-1111-4111-8111-000000000001");
    private static final UUID ADMIN_ID = UUID.fromString("22222222-2222-4222-8222-000000000002");
    private static final UUID RESP1_ID = UUID.fromString("22222222-2222-4222-8222-000000000007");
    private static final UUID INCIDENT_ID = UUID.fromString("cccccccc-cccc-4ccc-8ccc-000000000001");
    private static final UUID CONF_ID = UUID.fromString("77777777-7777-4777-8777-000000000010");
    private static final UUID RECEIPT_ID = UUID.fromString("88888888-8888-4888-8888-000000000010");
    private static final UUID TASK_ID = UUID.fromString("90000000-0000-4000-8000-000000000001");
    private static final UUID REQ_ID = UUID.fromString("91000000-0000-4000-8000-000000000001");

    @Autowired private MockMvc mockMvc;

    @MockitoBean private SessionAuthenticator sessionAuthenticator;
    @MockitoBean private IncidentService incidentService;
    @MockitoBean private TaskDispatchService taskDispatchService;

    private void mockAdmin() {
        when(sessionAuthenticator.authenticate("admin-token"))
                .thenReturn(
                        Optional.of(
                                new AuthenticatedActor(
                                        ADMIN_ID,
                                        "admin.east",
                                        "李华",
                                        ActorRole.DUTY_ADMIN,
                                        EAST_ID,
                                        Set.of(EAST_ID),
                                        UUID.randomUUID(),
                                        Instant.parse("2026-12-05T12:00:00Z"))));
    }

    private void mockResponder() {
        when(sessionAuthenticator.authenticate("resp-token"))
                .thenReturn(
                        Optional.of(
                                new AuthenticatedActor(
                                        RESP1_ID,
                                        "responder.east1",
                                        "赵强",
                                        ActorRole.RESPONDER,
                                        EAST_ID,
                                        Set.of(),
                                        UUID.randomUUID(),
                                        Instant.parse("2026-12-05T12:00:00Z"))));
    }

    @Test
    void dispatchesTasksReturns201OnFirstExecuteAnd200OnReplay() throws Exception {
        mockAdmin();
        TaskSummaryVO task = sampleTaskSummary();
        when(taskDispatchService.executeDispatch(any(), eq(INCIDENT_ID), any(), eq("disp-1"), any()))
                .thenReturn(
                        new ExecuteTaskDispatchResponse(
                                false,
                                RECEIPT_ID,
                                CONF_ID,
                                INCIDENT_ID,
                                "IN_PROGRESS",
                                4L,
                                "2026-12-05T09:05:00Z",
                                List.of(task)))
                .thenReturn(
                        new ExecuteTaskDispatchResponse(
                                true,
                                RECEIPT_ID,
                                CONF_ID,
                                INCIDENT_ID,
                                "IN_PROGRESS",
                                4L,
                                "2026-12-05T09:05:00Z",
                                List.of(task)));

        String body = "{\"confirmationId\":\"" + CONF_ID + "\",\"expectedIncidentVersion\":3}";

        mockMvc.perform(
                        post("/api/v1/incidents/{id}/dispatches", INCIDENT_ID)
                                .header("Authorization", "Bearer admin-token")
                                .header("Idempotency-Key", "disp-1")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.replayed").value(false))
                .andExpect(jsonPath("$.incidentPhase").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.tasks[0].taskId").value(TASK_ID.toString()));

        mockMvc.perform(
                        post("/api/v1/incidents/{id}/dispatches", INCIDENT_ID)
                                .header("Authorization", "Bearer admin-token")
                                .header("Idempotency-Key", "disp-1")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed").value(true));
    }

    @Test
    void returns409ResponderIneligibleWhenDispatchRejected() throws Exception {
        mockAdmin();
        when(taskDispatchService.executeDispatch(any(), eq(INCIDENT_ID), any(), any(), any()))
                .thenThrow(
                        BizException.conflict(
                                ErrorCode.RESPONDER_INELIGIBLE, "所选派发清单中存在无资格负责人"));

        mockMvc.perform(
                        post("/api/v1/incidents/{id}/dispatches", INCIDENT_ID)
                                .header("Authorization", "Bearer admin-token")
                                .header("Idempotency-Key", "disp-bad")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"confirmationId\":\""
                                                + CONF_ID
                                                + "\",\"expectedIncidentVersion\":3}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RESPONDER_INELIGIBLE"));
    }

    @Test
    void responderQueriesOwnTasksAndTaskDetailWithHistoricalBasisCitations() throws Exception {
        mockResponder();
        when(taskDispatchService.listTasks(any(), eq(null), eq(null), eq(null), eq(null), eq(1), eq(20)))
                .thenReturn(new TaskListResponse(1, 20, 1L, List.of(sampleTaskSummary())));
        when(taskDispatchService.getTaskDetail(any(), eq(TASK_ID)))
                .thenReturn(
                        new TaskDetailResponse(
                                TASK_ID,
                                INCIDENT_ID,
                                REQ_ID,
                                EAST_ID,
                                "EAST",
                                "东校区",
                                "东门地下通道警戒线布设",
                                "完成警戒封控与绕行引导",
                                true,
                                RESP1_ID,
                                "responder.east1",
                                "赵强",
                                "ASSIGNED",
                                "拉设警戒线并回传现场照片",
                                "draft:item-1",
                                CONF_ID,
                                ADMIN_ID,
                                "李华",
                                "2026-12-05T09:05:00Z",
                                1L,
                                new TaskIncidentSummaryVO(
                                        INCIDENT_ID,
                                        EAST_ID,
                                        "EAST",
                                        "东校区",
                                        "东门地下通道",
                                        "IN_PROGRESS",
                                        "HIGH",
                                        "暴雨黄色预警",
                                        "2026-12-05T08:35:00Z"),
                                List.of(),
                                List.of(
                                        new TaskBasisCitationVO(
                                                UUID.randomUUID(),
                                                UUID.randomUUID(),
                                                1L,
                                                true,
                                                "依据防汛预案第2条",
                                                "第2章 > 第2条",
                                                "2026.1",
                                                "东校区暴雨防汛应急预案"))));

        mockMvc.perform(get("/api/v1/tasks").header("Authorization", "Bearer resp-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].currentAssigneeLogin").value("responder.east1"));

        mockMvc.perform(
                        get("/api/v1/tasks/{taskId}", TASK_ID)
                                .header("Authorization", "Bearer resp-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.basisCitations[0].edition").value("2026.1"))
                .andExpect(jsonPath("$.incidentSummary.currentRisk").value("HIGH"));
    }

    private static TaskSummaryVO sampleTaskSummary() {
        return new TaskSummaryVO(
                TASK_ID,
                INCIDENT_ID,
                REQ_ID,
                EAST_ID,
                "EAST",
                "东校区",
                "东门地下通道",
                "IN_PROGRESS",
                "HIGH",
                "东门地下通道警戒线布设",
                "完成警戒封控与绕行引导",
                true,
                RESP1_ID,
                "responder.east1",
                "赵强",
                "ASSIGNED",
                "拉设警戒线并回传现场照片",
                "draft:item-1",
                CONF_ID,
                "2026-12-05T09:05:00Z",
                1L);
    }
}
