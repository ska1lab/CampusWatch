package com.campuswatch.module.incident;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.campuswatch.framework.common.error.BizException;
import com.campuswatch.framework.common.error.ErrorCode;
import com.campuswatch.framework.common.security.ActorRole;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.module.confirmation.controller.vo.CloseIncidentDraftPayloadVO;
import com.campuswatch.module.confirmation.controller.vo.ClosureEvidenceRefVO;
import com.campuswatch.module.confirmation.controller.vo.ReviewedCloseIncidentSnapshotVO;
import com.campuswatch.module.confirmation.service.ActionDraftService;
import com.campuswatch.module.confirmation.service.CloseIncidentConfirmationExecutionContext;
import com.campuswatch.module.identity.service.IdentityAuthorizationService;
import com.campuswatch.module.incident.controller.vo.ExecuteIncidentClosureRequest;
import com.campuswatch.module.incident.controller.vo.ExecuteIncidentClosureResponse;
import com.campuswatch.module.incident.dal.IncidentClosureMapper;
import com.campuswatch.module.incident.dal.IncidentMapper;
import com.campuswatch.module.incident.dal.IncidentRequirementMapper;
import com.campuswatch.module.incident.dal.IncidentTaskMapper;
import com.campuswatch.module.incident.dal.dataobject.IncidentClosureRow;
import com.campuswatch.module.incident.dal.dataobject.IncidentDO;
import com.campuswatch.module.incident.dal.dataobject.IncidentRequirementDO;
import com.campuswatch.module.incident.dal.dataobject.IncidentSummaryRow;
import com.campuswatch.module.incident.dal.dataobject.IncidentTaskDO;
import com.campuswatch.module.incident.service.IncidentClosureService;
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
class IncidentClosureServiceTest {

    private static final UUID EAST_ID = UUID.fromString("11111111-1111-4111-8111-000000000001");
    private static final UUID ADMIN_ID = UUID.fromString("22222222-2222-4222-8222-000000000002");
    private static final UUID INCIDENT_ID = UUID.fromString("cccccccc-cccc-4ccc-8ccc-000000000001");
    private static final UUID REQ1_ID = UUID.fromString("91000000-0000-4000-8000-000000000001");
    private static final UUID REQ2_ID = UUID.fromString("91000000-0000-4000-8000-000000000002");
    private static final UUID DRAFT_ID = UUID.fromString("55555555-5555-4555-8555-000000000031");
    private static final UUID CONF_ID = UUID.fromString("77777777-7777-4777-8777-000000000031");
    private static final UUID RECEIPT_ID = UUID.fromString("88888888-8888-4888-8888-000000000031");

    @Mock private IncidentMapper incidentMapper;
    @Mock private IncidentRequirementMapper requirementMapper;
    @Mock private IncidentTaskMapper taskMapper;
    @Mock private IncidentClosureMapper closureMapper;
    @Mock private ActionDraftService actionDraftService;
    @Mock private CommandReceiptService commandReceiptService;
    @Mock private AuditTrailService auditTrailService;

    private IncidentClosureService service;
    private final Instant fixedNow = Instant.parse("2026-12-05T09:40:00Z");

    @BeforeEach
    void setUp() {
        service =
                new IncidentClosureService(
                        incidentMapper,
                        requirementMapper,
                        taskMapper,
                        closureMapper,
                        actionDraftService,
                        new IdentityAuthorizationService(null),
                        commandReceiptService,
                        auditTrailService,
                        TransactionOperations.withoutTransaction(),
                        new ObjectMapper(),
                        Clock.fixed(fixedNow, ZoneOffset.UTC));
    }

    @Test
    void normalClosureBlockedWhenOnlyOneOfTwoRequiredTasksAccepted() {
        AuthenticatedActor admin = adminActor();
        IncidentDO inc = incident("IN_PROGRESS", 5L);
        mockConfirmedClosure(
                inc,
                new CloseIncidentDraftPayloadVO(
                        "NORMAL", "尝试提前结案", null, List.of(), List.of()));

        when(requirementMapper.selectByIncidentId(INCIDENT_ID))
                .thenReturn(List.of(req(REQ1_ID, "警戒封控", true), req(REQ2_ID, "抽水排涝", true)));
        when(taskMapper.selectByIncidentId(INCIDENT_ID))
                .thenReturn(
                        List.of(
                                task(REQ1_ID, "ACCEPTED", "警戒封控"),
                                task(REQ2_ID, "SUBMITTED", "抽水排涝")));

        assertThatThrownBy(
                        () ->
                                service.executeClosure(
                                        admin,
                                        INCIDENT_ID,
                                        new ExecuteIncidentClosureRequest(CONF_ID, 5L),
                                        "close-blocked-1",
                                        "trace-cb-1"))
                .isInstanceOf(BizException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.CLOSURE_PRECONDITION_FAILED);

        verify(closureMapper, never()).insertClosure(any());
        verify(incidentMapper, never()).transitionPhase(any(), eq(5L), eq("CLOSED"), any());
    }

    @Test
    void zeroTaskClosureBlockedIfAnyTaskWasPreviouslyDispatched() {
        AuthenticatedActor admin = adminActor();
        IncidentDO inc = incident("IN_PROGRESS", 5L);
        mockConfirmedClosure(
                inc,
                new CloseIncidentDraftPayloadVO(
                        "ZERO_TASK",
                        "现场核实无隐患",
                        "无需派发",
                        List.of(new ClosureEvidenceRefVO("核查记录", "无异常", "FIELD_VERIFICATION", null)),
                        List.of()));

        when(requirementMapper.selectByIncidentId(INCIDENT_ID))
                .thenReturn(List.of(req(REQ1_ID, "可选任务", false)));
        when(taskMapper.selectByIncidentId(INCIDENT_ID))
                .thenReturn(List.of(task(REQ1_ID, "CANCELLED", "曾派发但已撤销")));

        assertThatThrownBy(
                        () ->
                                service.executeClosure(
                                        admin,
                                        INCIDENT_ID,
                                        new ExecuteIncidentClosureRequest(CONF_ID, 5L),
                                        "close-zero-blocked",
                                        "trace-zb-1"))
                .isInstanceOf(BizException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.CLOSURE_PRECONDITION_FAILED);

        verify(closureMapper, never()).insertClosure(any());
    }

    @Test
    void zeroTaskClosureSucceedsForUnassignedVerifiedFireIncident() {
        AuthenticatedActor admin = adminActor();
        IncidentDO inc = incident("ACCEPTED", 1L);
        inc.setCurrentRisk(null);
        mockConfirmedClosure(
                inc,
                new CloseIncidentDraftPayloadVO(
                        "ZERO_TASK",
                        "教学楼三层现场核实无火情，系粉尘误报。",
                        "经核实无安全隐患，无需派发处置任务。",
                        List.of(new ClosureEvidenceRefVO("红外测温核查", "烟感正常无明火", "FIELD_VERIFICATION", null)),
                        List.of()));

        when(requirementMapper.selectByIncidentId(INCIDENT_ID)).thenReturn(List.of());
        when(taskMapper.selectByIncidentId(INCIDENT_ID)).thenReturn(List.of());
        when(incidentMapper.transitionPhase(INCIDENT_ID, 1L, "CLOSED", fixedNow)).thenReturn(1);
        when(commandReceiptService.recordReceipt(
                        eq(ADMIN_ID),
                        eq("CLOSE_INCIDENT"),
                        eq("close-fire-1"),
                        any(),
                        eq(CONF_ID),
                        eq(INCIDENT_ID),
                        any(),
                        eq(fixedNow)))
                .thenReturn(
                        new CommandReceiptRecord(
                                RECEIPT_ID,
                                ADMIN_ID,
                                "CLOSE_INCIDENT",
                                "close-fire-1",
                                "digest",
                                CONF_ID,
                                INCIDENT_ID,
                                "{}",
                                fixedNow));

        IncidentClosureRow clRow = new IncidentClosureRow();
        clRow.setIncidentId(INCIDENT_ID);
        clRow.setMode("ZERO_TASK");
        clRow.setConclusion("教学楼三层现场核实无火情，系粉尘误报。");
        clRow.setNoTaskReason("经核实无安全隐患，无需派发处置任务。");
        clRow.setVerifiedEvidenceRefs("[]");
        clRow.setConfirmationId(CONF_ID);
        clRow.setClosedBy(ADMIN_ID);
        clRow.setClosedByName("李华");
        clRow.setClosedAt(fixedNow);
        clRow.setFactCutoff(fixedNow);
        when(closureMapper.selectRowByIncidentId(INCIDENT_ID)).thenReturn(clRow);
        when(closureMapper.selectAttachmentsByIncidentId(INCIDENT_ID)).thenReturn(List.of());

        IncidentSummaryRow sumRow = new IncidentSummaryRow();
        sumRow.setIncidentId(INCIDENT_ID);
        sumRow.setCampusId(EAST_ID);
        sumRow.setCampusCode("EAST");
        sumRow.setCampusName("东校区");
        sumRow.setPhase("CLOSED");
        sumRow.setAcceptedAt(fixedNow.minusSeconds(600));
        sumRow.setAcceptedBy(ADMIN_ID);
        sumRow.setAcceptedByName("李华");
        sumRow.setVersion(2L);
        when(incidentMapper.selectSummaryById(INCIDENT_ID)).thenReturn(sumRow);

        ExecuteIncidentClosureResponse resp =
                service.executeClosure(
                        admin,
                        INCIDENT_ID,
                        new ExecuteIncidentClosureRequest(CONF_ID, 1L),
                        "close-fire-1",
                        "trace-fire-1");

        assertThat(resp.replayed()).isFalse();
        assertThat(resp.closure().mode()).isEqualTo("ZERO_TASK");
        assertThat(resp.incident().phase()).isEqualTo("CLOSED");
        verify(closureMapper).insertClosure(any());
        verify(actionDraftService).markDraftExecuted(DRAFT_ID, fixedNow);
    }

    private void mockConfirmedClosure(IncidentDO inc, CloseIncidentDraftPayloadVO payload) {
        when(incidentMapper.selectByIdForUpdate(INCIDENT_ID)).thenReturn(inc);
        when(commandReceiptService.findByActorOperationAndKey(eq(ADMIN_ID), eq("CLOSE_INCIDENT"), any()))
                .thenReturn(Optional.empty());
        ReviewedCloseIncidentSnapshotVO snap =
                new ReviewedCloseIncidentSnapshotVO(
                        payload,
                        INCIDENT_ID,
                        EAST_ID,
                        inc.getPhase(),
                        inc.getCurrentRisk(),
                        inc.getVersion());
        when(actionDraftService.lockCloseIncidentConfirmationForExecution(CONF_ID))
                .thenReturn(
                        Optional.of(
                                new CloseIncidentConfirmationExecutionContext(
                                        CONF_ID,
                                        ADMIN_ID,
                                        ActionDraftService.ACTION_CLOSE_INCIDENT,
                                        INCIDENT_ID,
                                        inc.getVersion(),
                                        DRAFT_ID,
                                        1,
                                        1,
                                        ActionDraftService.STATUS_CONFIRMED,
                                        "digest",
                                        snap,
                                        fixedNow)));
        when(commandReceiptService.findByConfirmationId(CONF_ID)).thenReturn(Optional.empty());
        when(actionDraftService.hasInvalidCriticalCitations(DRAFT_ID, 1)).thenReturn(false);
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

    private IncidentDO incident(String phase, long version) {
        IncidentDO inc = new IncidentDO();
        inc.setId(INCIDENT_ID);
        inc.setCampusId(EAST_ID);
        inc.setPhase(phase);
        inc.setCurrentRisk("HIGH");
        inc.setVersion(version);
        return inc;
    }

    private IncidentRequirementDO req(UUID id, String desc, boolean required) {
        IncidentRequirementDO r = new IncidentRequirementDO();
        r.setId(id);
        r.setIncidentId(INCIDENT_ID);
        r.setDescription(desc);
        r.setRequired(required);
        return r;
    }

    private IncidentTaskDO task(UUID reqId, String status, String title) {
        IncidentTaskDO t = new IncidentTaskDO();
        t.setId(UUID.randomUUID());
        t.setIncidentId(INCIDENT_ID);
        t.setRequirementId(reqId);
        t.setStatus(status);
        t.setTitle(title);
        return t;
    }
}
