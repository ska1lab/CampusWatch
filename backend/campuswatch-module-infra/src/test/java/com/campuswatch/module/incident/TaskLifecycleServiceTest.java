package com.campuswatch.module.incident;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.campuswatch.framework.common.error.BizException;
import com.campuswatch.framework.common.error.ErrorCode;
import com.campuswatch.framework.common.security.ActorRole;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.module.confirmation.controller.vo.ReviewedTaskCancellationSnapshotVO;
import com.campuswatch.module.confirmation.service.ActionDraftService;
import com.campuswatch.module.confirmation.service.TaskCancellationConfirmationExecutionContext;
import com.campuswatch.module.file.service.FileAssetService;
import com.campuswatch.module.identity.service.IdentityAuthorizationService;
import com.campuswatch.module.incident.controller.vo.ExecuteTaskCancellationRequest;
import com.campuswatch.module.incident.controller.vo.ExecuteTaskCancellationResponse;
import com.campuswatch.module.incident.controller.vo.ReviewTaskRequest;
import com.campuswatch.module.incident.controller.vo.ReviewTaskResponse;
import com.campuswatch.module.incident.controller.vo.SubmitTaskFeedbackRequest;
import com.campuswatch.module.incident.controller.vo.SubmitTaskFeedbackResponse;
import com.campuswatch.module.incident.controller.vo.TaskDetailResponse;
import com.campuswatch.module.incident.controller.vo.TaskIncidentSummaryVO;
import com.campuswatch.module.incident.dal.IncidentMapper;
import com.campuswatch.module.incident.dal.IncidentRequirementMapper;
import com.campuswatch.module.incident.dal.IncidentTaskMapper;
import com.campuswatch.module.incident.dal.TaskFeedbackMapper;
import com.campuswatch.module.incident.dal.TaskReviewMapper;
import com.campuswatch.module.incident.dal.dataobject.IncidentDO;
import com.campuswatch.module.incident.dal.dataobject.IncidentRequirementDO;
import com.campuswatch.module.incident.dal.dataobject.IncidentRequirementRow;
import com.campuswatch.module.incident.dal.dataobject.IncidentTaskDO;
import com.campuswatch.module.incident.dal.dataobject.TaskFeedbackDO;
import com.campuswatch.module.incident.dal.dataobject.TaskFeedbackRow;
import com.campuswatch.module.incident.dal.dataobject.TaskReviewRow;
import com.campuswatch.module.incident.service.TaskDispatchService;
import com.campuswatch.module.incident.service.TaskLifecycleService;
import com.campuswatch.module.tracking.service.AuditTrailService;
import com.campuswatch.module.tracking.service.CommandReceiptRecord;
import com.campuswatch.module.tracking.service.CommandReceiptService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionOperations;
import tools.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
class TaskLifecycleServiceTest {

    private static final UUID EAST_ID = UUID.fromString("11111111-1111-4111-8111-000000000001");
    private static final UUID ADMIN_ID = UUID.fromString("22222222-2222-4222-8222-000000000002");
    private static final UUID RESP1_ID = UUID.fromString("22222222-2222-4222-8222-000000000007");
    private static final UUID RESP2_ID = UUID.fromString("22222222-2222-4222-8222-000000000008");
    private static final UUID INCIDENT_ID = UUID.fromString("cccccccc-cccc-4ccc-8ccc-000000000001");
    private static final UUID REQ_ID = UUID.fromString("91000000-0000-4000-8000-000000000001");
    private static final UUID TASK_ID = UUID.fromString("90000000-0000-4000-8000-000000000001");
    private static final UUID FEEDBACK_ID = UUID.fromString("f1000000-0000-4000-8000-000000000001");
    private static final UUID DRAFT_ID = UUID.fromString("55555555-5555-4555-8555-000000000021");
    private static final UUID CONF_ID = UUID.fromString("77777777-7777-4777-8777-000000000021");
    private static final UUID RECEIPT_ID = UUID.fromString("88888888-8888-4888-8888-000000000021");

    @Mock private IncidentMapper incidentMapper;
    @Mock private IncidentRequirementMapper requirementMapper;
    @Mock private IncidentTaskMapper taskMapper;
    @Mock private TaskFeedbackMapper feedbackMapper;
    @Mock private TaskReviewMapper reviewMapper;
    @Mock private TaskDispatchService taskDispatchService;
    @Mock private ActionDraftService actionDraftService;
    @Mock private FileAssetService fileAssetService;
    @Mock private CommandReceiptService commandReceiptService;
    @Mock private AuditTrailService auditTrailService;

    private TaskLifecycleService service;
    private final Instant fixedNow = Instant.parse("2026-12-05T09:30:00Z");

    @BeforeEach
    void setUp() {
        service =
                new TaskLifecycleService(
                        incidentMapper,
                        requirementMapper,
                        taskMapper,
                        feedbackMapper,
                        reviewMapper,
                        taskDispatchService,
                        actionDraftService,
                        fileAssetService,
                        new IdentityAuthorizationService(null),
                        commandReceiptService,
                        auditTrailService,
                        TransactionOperations.withoutTransaction(),
                        new ObjectMapper(),
                        Clock.fixed(fixedNow, ZoneOffset.UTC));
    }

    @Test
    void responderSubmitsFinalResultTransitionsAssignedToSubmitted() {
        AuthenticatedActor responder = responderActor(RESP1_ID);
        IncidentDO inc = incident("IN_PROGRESS", 4L);
        IncidentTaskDO task = task("ASSIGNED", RESP1_ID, 1L, 1L);

        when(taskMapper.selectById(TASK_ID)).thenReturn(task);
        when(incidentMapper.selectByIdForUpdate(INCIDENT_ID)).thenReturn(inc);
        when(taskMapper.selectByIdForUpdate(TASK_ID)).thenReturn(task);
        when(taskMapper.transitionStatus(TASK_ID, 1L, "SUBMITTED", fixedNow)).thenReturn(1);
        when(feedbackMapper.selectRowById(any()))
                .thenAnswer(
                        inv -> {
                            TaskFeedbackRow row = new TaskFeedbackRow();
                            row.setFeedbackId(inv.getArgument(0));
                            row.setTaskId(TASK_ID);
                            row.setAuthorId(RESP1_ID);
                            row.setAuthorName("赵强");
                            row.setKind("FINAL_RESULT");
                            row.setContent("已完成警戒线布设");
                            row.setAssignmentVersion(1L);
                            row.setTaskVersion(2L);
                            row.setSubmittedAt(fixedNow);
                            return row;
                        });
        when(feedbackMapper.selectAttachmentsByFeedbackId(any())).thenReturn(List.of());
        when(taskDispatchService.getTaskDetail(responder, TASK_ID))
                .thenReturn(sampleTaskDetail("SUBMITTED", 2L));

        SubmitTaskFeedbackResponse resp =
                service.submitFeedback(
                        responder,
                        TASK_ID,
                        new SubmitTaskFeedbackRequest("FINAL_RESULT", "已完成警戒线布设", 1L, List.of()),
                        null,
                        "trace-fb-1");

        assertThat(resp.replayed()).isFalse();
        assertThat(resp.task().status()).isEqualTo("SUBMITTED");
        assertThat(resp.feedback().kind()).isEqualTo("FINAL_RESULT");
        verify(taskMapper).transitionStatus(TASK_ID, 1L, "SUBMITTED", fixedNow);
        verify(auditTrailService)
                .recordFact(
                        eq("TASK"),
                        eq(TASK_ID),
                        eq(2L),
                        eq(1),
                        eq("TASK_RESULT_SUBMITTED"),
                        eq(EAST_ID),
                        eq(RESP1_ID),
                        eq(fixedNow),
                        eq("ASSIGNED"),
                        eq("SUBMITTED"),
                        eq(INCIDENT_ID),
                        eq(TASK_ID),
                        eq(null),
                        eq("RESPONDER"),
                        any());
    }

    @Test
    void oldAssigneeAfterReassignmentGets404WhenSubmittingFeedback() {
        AuthenticatedActor oldResponder = responderActor(RESP1_ID);
        IncidentDO inc = incident("IN_PROGRESS", 5L);
        IncidentTaskDO reassignedTask = task("ASSIGNED", RESP2_ID, 2L, 2L);

        when(taskMapper.selectById(TASK_ID)).thenReturn(reassignedTask);
        when(incidentMapper.selectByIdForUpdate(INCIDENT_ID)).thenReturn(inc);
        when(taskMapper.selectByIdForUpdate(TASK_ID)).thenReturn(reassignedTask);

        assertThatThrownBy(
                        () ->
                                service.submitFeedback(
                                        oldResponder,
                                        TASK_ID,
                                        new SubmitTaskFeedbackRequest("PROGRESS", "旧负责人尝试提交", 2L, List.of()),
                                        null,
                                        "trace-old"))
                .isInstanceOf(BizException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.NOT_FOUND);

        verify(taskMapper, never()).transitionStatus(any(), eq(2L), any(), any());
    }

    @Test
    void adminCannotReviewTaskWhileStillInProgressOrWithStaleFeedback() {
        AuthenticatedActor admin = adminActor();
        IncidentDO inc = incident("IN_PROGRESS", 4L);
        IncidentTaskDO inProgressTask = task("IN_PROGRESS", RESP1_ID, 2L, 1L);

        when(taskMapper.selectById(TASK_ID)).thenReturn(inProgressTask);
        when(incidentMapper.selectByIdForUpdate(INCIDENT_ID)).thenReturn(inc);
        when(taskMapper.selectByIdForUpdate(TASK_ID)).thenReturn(inProgressTask);

        assertThatThrownBy(
                        () ->
                                service.reviewTask(
                                        admin,
                                        TASK_ID,
                                        new ReviewTaskRequest(FEEDBACK_ID, "ACCEPT", "ok", 2L),
                                        null,
                                        "trace-rev-1"))
                .isInstanceOf(BizException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.VERSION_CONFLICT);

        // Now task is SUBMITTED, but feedbackId does not match latest FINAL_RESULT
        IncidentTaskDO submittedTask = task("SUBMITTED", RESP1_ID, 3L, 1L);
        TaskFeedbackDO latest = new TaskFeedbackDO();
        latest.setId(UUID.randomUUID());
        when(taskMapper.selectById(TASK_ID)).thenReturn(submittedTask);
        when(taskMapper.selectByIdForUpdate(TASK_ID)).thenReturn(submittedTask);
        when(feedbackMapper.selectLatestFinalResultForAssignment(TASK_ID, 1L)).thenReturn(latest);

        assertThatThrownBy(
                        () ->
                                service.reviewTask(
                                        admin,
                                        TASK_ID,
                                        new ReviewTaskRequest(FEEDBACK_ID, "ACCEPT", "ok", 3L),
                                        null,
                                        "trace-rev-2"))
                .isInstanceOf(BizException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.VERSION_CONFLICT);
    }

    @Test
    void adminRejectRequiresReasonAndReturnsTaskToInProgress() {
        AuthenticatedActor admin = adminActor();
        assertThatThrownBy(
                        () ->
                                service.reviewTask(
                                        admin,
                                        TASK_ID,
                                        new ReviewTaskRequest(FEEDBACK_ID, "REJECT", "   ", 2L),
                                        null,
                                        "trace-rej-empty"))
                .isInstanceOf(BizException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.VALIDATION_ERROR);

        IncidentDO inc = incident("IN_PROGRESS", 4L);
        IncidentTaskDO submittedTask = task("SUBMITTED", RESP1_ID, 2L, 1L);
        TaskFeedbackDO latest = new TaskFeedbackDO();
        latest.setId(FEEDBACK_ID);
        when(taskMapper.selectById(TASK_ID)).thenReturn(submittedTask);
        when(incidentMapper.selectByIdForUpdate(INCIDENT_ID)).thenReturn(inc);
        when(taskMapper.selectByIdForUpdate(TASK_ID)).thenReturn(submittedTask);
        when(feedbackMapper.selectLatestFinalResultForAssignment(TASK_ID, 1L)).thenReturn(latest);
        when(reviewMapper.selectRowByFeedbackId(FEEDBACK_ID)).thenReturn(null);
        when(taskMapper.transitionStatus(TASK_ID, 2L, "IN_PROGRESS", fixedNow)).thenReturn(1);
        when(reviewMapper.selectRowById(any()))
                .thenAnswer(
                        inv -> {
                            TaskReviewRow rr = new TaskReviewRow();
                            rr.setReviewId(inv.getArgument(0));
                            rr.setTaskId(TASK_ID);
                            rr.setFeedbackId(FEEDBACK_ID);
                            rr.setAdminId(ADMIN_ID);
                            rr.setAdminName("李华");
                            rr.setResult("REJECT");
                            rr.setReason("请补充北侧入口绕行牌照片");
                            rr.setReviewedAt(fixedNow);
                            return rr;
                        });
        when(taskDispatchService.getTaskDetail(admin, TASK_ID))
                .thenReturn(sampleTaskDetail("IN_PROGRESS", 3L));

        ReviewTaskResponse resp =
                service.reviewTask(
                        admin,
                        TASK_ID,
                        new ReviewTaskRequest(FEEDBACK_ID, "REJECT", "请补充北侧入口绕行牌照片", 2L),
                        null,
                        "trace-rej-ok");
        assertThat(resp.review().result()).isEqualTo("REJECT");
        assertThat(resp.task().status()).isEqualTo("IN_PROGRESS");
    }

    @Test
    void spoofingCancelTaskConfirmationForWaiveReturns409AndLeavesBothRowsUntouched() {
        AuthenticatedActor admin = adminActor();
        IncidentDO inc = incident("IN_PROGRESS", 4L);
        IncidentTaskDO task = task("ASSIGNED", RESP1_ID, 1L, 1L);

        when(taskMapper.selectById(TASK_ID)).thenReturn(task);
        when(incidentMapper.selectByIdForUpdate(INCIDENT_ID)).thenReturn(inc);
        when(commandReceiptService.findByActorOperationAndKey(ADMIN_ID, "CANCEL_AND_WAIVE", "k-spoof"))
                .thenReturn(Optional.empty());
        ReviewedTaskCancellationSnapshotVO snap =
                new ReviewedTaskCancellationSnapshotVO(
                        INCIDENT_ID,
                        EAST_ID,
                        4L,
                        TASK_ID,
                        1L,
                        "抽排任务",
                        "ASSIGNED",
                        REQ_ID,
                        "必办抽排",
                        true,
                        ActionDraftService.ACTION_CANCEL_TASK,
                        "普通撤销",
                        null);
        when(actionDraftService.lockTaskCancellationConfirmationForExecution(CONF_ID))
                .thenReturn(
                        Optional.of(
                                new TaskCancellationConfirmationExecutionContext(
                                        CONF_ID,
                                        ADMIN_ID,
                                        ActionDraftService.ACTION_CANCEL_TASK,
                                        TASK_ID,
                                        1L,
                                        DRAFT_ID,
                                        1,
                                        1,
                                        ActionDraftService.STATUS_CONFIRMED,
                                        "digest",
                                        snap,
                                        fixedNow)));
        when(commandReceiptService.findByConfirmationId(CONF_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(
                        () ->
                                service.cancelTask(
                                        admin,
                                        TASK_ID,
                                        new ExecuteTaskCancellationRequest(
                                                "CANCEL_AND_WAIVE", CONF_ID, 4L, 1L, "伪造豁免理由"),
                                        "k-spoof",
                                        "trace-spoof"))
                .isInstanceOf(BizException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.STALE_CONFIRMATION);

        verify(taskMapper, never()).cancelTask(any(), eq(1L), any(), any());
        verify(requirementMapper, never()).markWaived(any(), any(), any(), any(), any());
        verify(commandReceiptService, never())
                .recordReceipt(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void cancelAndWaiveWithoutWaiverReasonReturns422BeforeMutatingRows() {
        AuthenticatedActor admin = adminActor();
        assertThatThrownBy(
                        () ->
                                service.cancelTask(
                                        admin,
                                        TASK_ID,
                                        new ExecuteTaskCancellationRequest(
                                                "CANCEL_AND_WAIVE", CONF_ID, 4L, 1L, "   "),
                                        "k-no-reason",
                                        "trace-422"))
                .isInstanceOf(BizException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.VALIDATION_ERROR);

        verify(taskMapper, never()).cancelTask(any(), eq(1L), any(), any());
        verify(requirementMapper, never()).markWaived(any(), any(), any(), any(), any());
    }

    @Test
    void cancelAndWaiveWritesSameConfirmationToTaskAndRequirementWithTwoFactsAndOneReceipt() {
        AuthenticatedActor admin = adminActor();
        IncidentDO inc = incident("IN_PROGRESS", 4L);
        IncidentTaskDO task = task("ASSIGNED", RESP1_ID, 1L, 1L);
        IncidentRequirementDO req = new IncidentRequirementDO();
        req.setId(REQ_ID);
        req.setIncidentId(INCIDENT_ID);
        req.setDescription("必办抽排");
        req.setRequired(true);

        ReviewedTaskCancellationSnapshotVO snap =
                new ReviewedTaskCancellationSnapshotVO(
                        INCIDENT_ID,
                        EAST_ID,
                        4L,
                        TASK_ID,
                        1L,
                        "抽排任务",
                        "ASSIGNED",
                        REQ_ID,
                        "必办抽排",
                        true,
                        ActionDraftService.ACTION_CANCEL_AND_WAIVE,
                        "现场积水已自然排干",
                        "物业与值班员复核确认无需继续履行抽排");

        when(taskMapper.selectById(TASK_ID)).thenReturn(task);
        when(incidentMapper.selectByIdForUpdate(INCIDENT_ID)).thenReturn(inc);
        when(commandReceiptService.findByActorOperationAndKey(ADMIN_ID, "CANCEL_AND_WAIVE", "k-waive"))
                .thenReturn(Optional.empty());
        when(actionDraftService.lockTaskCancellationConfirmationForExecution(CONF_ID))
                .thenReturn(
                        Optional.of(
                                new TaskCancellationConfirmationExecutionContext(
                                        CONF_ID,
                                        ADMIN_ID,
                                        ActionDraftService.ACTION_CANCEL_AND_WAIVE,
                                        TASK_ID,
                                        1L,
                                        DRAFT_ID,
                                        1,
                                        1,
                                        ActionDraftService.STATUS_CONFIRMED,
                                        "digest",
                                        snap,
                                        fixedNow)));
        when(commandReceiptService.findByConfirmationId(CONF_ID)).thenReturn(Optional.empty());
        when(taskMapper.selectByIdForUpdate(TASK_ID)).thenReturn(task);
        when(requirementMapper.selectByIdForUpdate(REQ_ID)).thenReturn(req);
        when(actionDraftService.hasInvalidCriticalCitations(DRAFT_ID, 1)).thenReturn(false);
        when(taskMapper.cancelTask(TASK_ID, 1L, CONF_ID, fixedNow)).thenReturn(1);
        when(requirementMapper.markWaived(
                        REQ_ID, fixedNow, "物业与值班员复核确认无需继续履行抽排", ADMIN_ID, CONF_ID))
                .thenReturn(1);
        when(incidentMapper.bumpVersion(INCIDENT_ID, 4L, fixedNow)).thenReturn(1);
        when(commandReceiptService.recordReceipt(
                        eq(ADMIN_ID),
                        eq("CANCEL_AND_WAIVE"),
                        eq("k-waive"),
                        any(),
                        eq(CONF_ID),
                        eq(TASK_ID),
                        any(),
                        eq(fixedNow)))
                .thenReturn(
                        new CommandReceiptRecord(
                                RECEIPT_ID,
                                ADMIN_ID,
                                "CANCEL_AND_WAIVE",
                                "k-waive",
                                "req-digest",
                                CONF_ID,
                                TASK_ID,
                                "{}",
                                fixedNow));
        when(taskDispatchService.getTaskDetail(admin, TASK_ID))
                .thenReturn(sampleTaskDetail("CANCELLED", 2L));
        IncidentRequirementRow reqRow = new IncidentRequirementRow();
        reqRow.setRequirementId(REQ_ID);
        reqRow.setIncidentId(INCIDENT_ID);
        reqRow.setDescription("必办抽排");
        reqRow.setRequired(true);
        reqRow.setWaivedAt(fixedNow);
        reqRow.setWaiverReason("物业与值班员复核确认无需继续履行抽排");
        reqRow.setWaivedBy(ADMIN_ID);
        reqRow.setWaivedByName("李华");
        reqRow.setWaiverConfirmationId(CONF_ID);
        when(requirementMapper.selectRowById(REQ_ID)).thenReturn(reqRow);

        ExecuteTaskCancellationResponse resp =
                service.cancelTask(
                        admin,
                        TASK_ID,
                        new ExecuteTaskCancellationRequest(
                                "CANCEL_AND_WAIVE",
                                CONF_ID,
                                4L,
                                1L,
                                "物业与值班员复核确认无需继续履行抽排"),
                        "k-waive",
                        "trace-waive");

        assertThat(resp.replayed()).isFalse();
        assertThat(resp.receiptId()).isEqualTo(RECEIPT_ID);
        assertThat(resp.requirement().waived()).isTrue();
        assertThat(resp.requirement().waiverConfirmationId()).isEqualTo(CONF_ID);
        verify(taskMapper).cancelTask(TASK_ID, 1L, CONF_ID, fixedNow);
        verify(requirementMapper)
                .markWaived(REQ_ID, fixedNow, "物业与值班员复核确认无需继续履行抽排", ADMIN_ID, CONF_ID);
        verify(auditTrailService, times(2))
                .recordFact(
                        any(), any(), any(Long.class), any(Integer.class), any(), any(), any(),
                        any(), any(), any(), any(), any(), eq(CONF_ID), any(), any());
        verify(commandReceiptService, times(1))
                .recordReceipt(any(), any(), any(), any(), eq(CONF_ID), any(), any(), any());
    }

    private AuthenticatedActor adminActor() {
        return new AuthenticatedActor(
                ADMIN_ID,
                "admin.east",
                "李华",
                ActorRole.DUTY_ADMIN,
                EAST_ID,
                Set.of(EAST_ID),
                UUID.randomUUID(),
                fixedNow.plusSeconds(3600));
    }

    private AuthenticatedActor responderActor(UUID id) {
        return new AuthenticatedActor(
                id,
                "responder.east",
                "赵强",
                ActorRole.RESPONDER,
                EAST_ID,
                Set.of(),
                UUID.randomUUID(),
                fixedNow.plusSeconds(3600));
    }

    private IncidentDO incident(String phase, long version) {
        IncidentDO inc = new IncidentDO();
        inc.setId(INCIDENT_ID);
        inc.setCampusId(EAST_ID);
        inc.setPhase(phase);
        inc.setCurrentRisk("HIGH");
        inc.setVersion(version);
        return inc;
    }

    private IncidentTaskDO task(String status, UUID assigneeId, long version, long assignmentVersion) {
        IncidentTaskDO task = new IncidentTaskDO();
        task.setId(TASK_ID);
        task.setIncidentId(INCIDENT_ID);
        task.setRequirementId(REQ_ID);
        task.setTitle("东门警戒线布设");
        task.setCurrentAssigneeId(assigneeId);
        task.setStatus(status);
        task.setVersion(version);
        task.setAssignmentVersion(assignmentVersion);
        return task;
    }

    private TaskDetailResponse sampleTaskDetail(String status, long version) {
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
                DRAFT_ID + ":item-1",
                CONF_ID,
                ADMIN_ID,
                "李华",
                fixedNow.toString(),
                version,
                new TaskIncidentSummaryVO(
                        INCIDENT_ID, EAST_ID, "EAST", "东校区", "东门", "IN_PROGRESS", "HIGH", null, null),
                List.of(),
                List.of());
    }
}
