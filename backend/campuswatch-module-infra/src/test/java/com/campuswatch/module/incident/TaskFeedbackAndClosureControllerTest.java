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
import com.campuswatch.module.incident.controller.vo.ExecuteIncidentClosureResponse;
import com.campuswatch.module.incident.controller.vo.ExecuteTaskCancellationResponse;
import com.campuswatch.module.incident.controller.vo.IncidentClosureVO;
import com.campuswatch.module.incident.controller.vo.IncidentRequirementVO;
import com.campuswatch.module.incident.controller.vo.IncidentSummaryVO;
import com.campuswatch.module.incident.controller.vo.IncidentTimelineEntryVO;
import com.campuswatch.module.incident.controller.vo.IncidentTimelineResponse;
import com.campuswatch.module.incident.controller.vo.ReviewTaskResponse;
import com.campuswatch.module.incident.controller.vo.SubmitTaskFeedbackResponse;
import com.campuswatch.module.incident.controller.vo.TaskDetailResponse;
import com.campuswatch.module.incident.controller.vo.TaskFeedbackVO;
import com.campuswatch.module.incident.controller.vo.TaskIncidentSummaryVO;
import com.campuswatch.module.incident.controller.vo.TaskReviewVO;
import com.campuswatch.module.incident.service.IncidentClosureService;
import com.campuswatch.module.incident.service.IncidentService;
import com.campuswatch.module.incident.service.IncidentTimelineService;
import com.campuswatch.module.incident.service.TaskDispatchService;
import com.campuswatch.module.incident.service.TaskLifecycleService;
import java.time.Instant;
import java.util.List;
import java.util.Map;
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

@WebMvcTest({TaskController.class, IncidentController.class})
@Import(WebFrameworkAutoConfiguration.class)
class TaskFeedbackAndClosureControllerTest {

    private static final UUID EAST_ID = UUID.fromString("11111111-1111-4111-8111-000000000001");
    private static final UUID ADMIN_ID = UUID.fromString("22222222-2222-4222-8222-000000000002");
    private static final UUID RESP1_ID = UUID.fromString("22222222-2222-4222-8222-000000000007");
    private static final UUID INCIDENT_ID = UUID.fromString("cccccccc-cccc-4ccc-8ccc-000000000001");
    private static final UUID TASK_ID = UUID.fromString("90000000-0000-4000-8000-000000000001");
    private static final UUID REQ_ID = UUID.fromString("91000000-0000-4000-8000-000000000001");
    private static final UUID FB_ID = UUID.fromString("f1000000-0000-4000-8000-000000000001");
    private static final UUID REV_ID = UUID.fromString("e1000000-0000-4000-8000-000000000001");
    private static final UUID CONF_ID = UUID.fromString("77777777-7777-4777-8777-000000000021");
    private static final UUID RECEIPT_ID = UUID.fromString("88888888-8888-4888-8888-000000000021");

    @Autowired private MockMvc mockMvc;

    @MockitoBean private SessionAuthenticator sessionAuthenticator;
    @MockitoBean private IncidentService incidentService;
    @MockitoBean private TaskDispatchService taskDispatchService;
    @MockitoBean private TaskLifecycleService taskLifecycleService;
    @MockitoBean private IncidentClosureService incidentClosureService;
    @MockitoBean private IncidentTimelineService incidentTimelineService;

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
    void submitFeedbackReviewCancelCloseAndTimelineEndpointsWork() throws Exception {
        mockResponder();
        mockAdmin();

        TaskDetailResponse submittedTask = sampleTask("SUBMITTED", 2L);
        when(taskLifecycleService.submitFeedback(any(), eq(TASK_ID), any(), eq("fb-1"), any()))
                .thenReturn(
                        new SubmitTaskFeedbackResponse(
                                false,
                                new TaskFeedbackVO(
                                        FB_ID,
                                        TASK_ID,
                                        RESP1_ID,
                                        "赵强",
                                        "FINAL_RESULT",
                                        "已完成现场处置",
                                        1L,
                                        2L,
                                        "2026-12-05T09:20:00Z",
                                        List.of(),
                                        null),
                                submittedTask));

        mockMvc.perform(
                        post("/api/v1/tasks/{taskId}/feedback", TASK_ID)
                                .header("Authorization", "Bearer resp-token")
                                .header("Idempotency-Key", "fb-1")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "kind": "FINAL_RESULT",
                                          "content": "已完成现场处置",
                                          "expectedTaskVersion": 1,
                                          "attachmentIds": []
                                        }
                                        """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.replayed").value(false))
                .andExpect(jsonPath("$.task.status").value("SUBMITTED"));

        when(taskLifecycleService.reviewTask(any(), eq(TASK_ID), any(), eq("rev-1"), any()))
                .thenReturn(
                        new ReviewTaskResponse(
                                false,
                                new TaskReviewVO(
                                        REV_ID,
                                        TASK_ID,
                                        FB_ID,
                                        ADMIN_ID,
                                        "李华",
                                        "ACCEPT",
                                        "符合要求",
                                        "2026-12-05T09:25:00Z"),
                                sampleTask("ACCEPTED", 3L)));

        mockMvc.perform(
                        post("/api/v1/tasks/{taskId}/reviews", TASK_ID)
                                .header("Authorization", "Bearer admin-token")
                                .header("Idempotency-Key", "rev-1")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "feedbackId": "%s",
                                          "result": "ACCEPT",
                                          "reason": "符合要求",
                                          "expectedTaskVersion": 2
                                        }
                                        """
                                                .formatted(FB_ID)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.review.result").value("ACCEPT"))
                .andExpect(jsonPath("$.task.status").value("ACCEPTED"));

        when(taskLifecycleService.cancelTask(any(), eq(TASK_ID), any(), eq("can-1"), any()))
                .thenReturn(
                        new ExecuteTaskCancellationResponse(
                                true,
                                RECEIPT_ID,
                                CONF_ID,
                                "CANCEL_AND_WAIVE",
                                5L,
                                "2026-12-05T09:30:00Z",
                                sampleTask("CANCELLED", 2L),
                                new IncidentRequirementVO(
                                        REQ_ID,
                                        INCIDENT_ID,
                                        "必办抽排",
                                        true,
                                        true,
                                        "2026-12-05T09:30:00Z",
                                        "无需履行",
                                        ADMIN_ID,
                                        "李华",
                                        CONF_ID,
                                        null,
                                        null,
                                        null)));

        mockMvc.perform(
                        post("/api/v1/tasks/{taskId}/cancellations", TASK_ID)
                                .header("Authorization", "Bearer admin-token")
                                .header("Idempotency-Key", "can-1")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "mode": "CANCEL_AND_WAIVE",
                                          "confirmationId": "%s",
                                          "expectedIncidentVersion": 4,
                                          "expectedTaskVersion": 1,
                                          "waiverReason": "无需履行"
                                        }
                                        """
                                                .formatted(CONF_ID)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed").value(true))
                .andExpect(jsonPath("$.requirement.waived").value(true));

        when(incidentClosureService.executeClosure(
                        any(), eq(INCIDENT_ID), any(), eq("close-1"), any()))
                .thenReturn(
                        new ExecuteIncidentClosureResponse(
                                false,
                                RECEIPT_ID,
                                CONF_ID,
                                new IncidentClosureVO(
                                        INCIDENT_ID,
                                        "NORMAL",
                                        "全部验收通过结案",
                                        null,
                                        List.of(),
                                        List.of(),
                                        CONF_ID,
                                        ADMIN_ID,
                                        "李华",
                                        "2026-12-05T09:40:00Z",
                                        "2026-12-05T09:40:00Z"),
                                new IncidentSummaryVO(
                                        INCIDENT_ID,
                                        EAST_ID,
                                        "EAST",
                                        "东校区",
                                        "东门",
                                        "CLOSED",
                                        "HIGH",
                                        null,
                                        null,
                                        "2026-12-05T08:35:00Z",
                                        ADMIN_ID,
                                        "李华",
                                        null,
                                        null,
                                        2L,
                                        1L,
                                        6L)));

        mockMvc.perform(
                        post("/api/v1/incidents/{incidentId}/closures", INCIDENT_ID)
                                .header("Authorization", "Bearer admin-token")
                                .header("Idempotency-Key", "close-1")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "confirmationId": "%s",
                                          "expectedIncidentVersion": 5
                                        }
                                        """
                                                .formatted(CONF_ID)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.incident.phase").value("CLOSED"));

        when(incidentTimelineService.getIncidentTimeline(any(), eq(INCIDENT_ID), eq(1), eq(50)))
                .thenReturn(
                        new IncidentTimelineResponse(
                                INCIDENT_ID,
                                EAST_ID,
                                "EAST",
                                "东校区",
                                "CLOSED",
                                "HIGH",
                                6L,
                                1,
                                50,
                                1L,
                                List.of(
                                        new IncidentTimelineEntryVO(
                                                UUID.randomUUID(),
                                                "INCIDENT",
                                                "INCIDENT_CLOSED",
                                                INCIDENT_ID,
                                                6L,
                                                1,
                                                ADMIN_ID,
                                                "admin.east",
                                                "李华",
                                                "2026-12-05T09:40:00Z",
                                                "IN_PROGRESS",
                                                "CLOSED",
                                                null,
                                                CONF_ID,
                                                "ADMIN",
                                                "人工确认事件结案（正常结案）",
                                                Map.of("mode", "NORMAL")))));

        mockMvc.perform(
                        get("/api/v1/incidents/{incidentId}/timeline", INCIDENT_ID)
                                .header("Authorization", "Bearer admin-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].kind").value("INCIDENT_CLOSED"));
    }

    @Test
    void closurePreconditionFailureMapsTo409() throws Exception {
        mockAdmin();
        when(incidentClosureService.executeClosure(any(), eq(INCIDENT_ID), any(), any(), any()))
                .thenThrow(
                        BizException.conflict(
                                ErrorCode.CLOSURE_PRECONDITION_FAILED, "必办事项尚未验收通过"));

        mockMvc.perform(
                        post("/api/v1/incidents/{incidentId}/closures", INCIDENT_ID)
                                .header("Authorization", "Bearer admin-token")
                                .header("Idempotency-Key", "close-fail")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {
                                          "confirmationId": "%s",
                                          "expectedIncidentVersion": 5
                                        }
                                        """
                                                .formatted(CONF_ID)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(ErrorCode.CLOSURE_PRECONDITION_FAILED));
    }

    private TaskDetailResponse sampleTask(String status, long version) {
        return new TaskDetailResponse(
                TASK_ID,
                INCIDENT_ID,
                REQ_ID,
                EAST_ID,
                "EAST",
                "东校区",
                "东门警戒线布设",
                "必办警戒",
                true,
                RESP1_ID,
                "responder.east1",
                "赵强",
                status,
                "现场拍照",
                "draft:item-1",
                CONF_ID,
                ADMIN_ID,
                "李华",
                "2026-12-05T09:05:00Z",
                version,
                new TaskIncidentSummaryVO(
                        INCIDENT_ID, EAST_ID, "EAST", "东校区", "东门", "IN_PROGRESS", "HIGH", null, null),
                List.of(),
                List.of());
    }
}
