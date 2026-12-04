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
import com.campuswatch.module.confirmation.controller.vo.ReviewedRiskSnapshotVO;
import com.campuswatch.module.confirmation.controller.vo.RiskBasisRefVO;
import com.campuswatch.module.confirmation.controller.vo.RiskDecisionDraftPayloadVO;
import com.campuswatch.module.confirmation.service.ActionDraftService;
import com.campuswatch.module.confirmation.service.RiskConfirmationExecutionContext;
import com.campuswatch.module.identity.service.IdentityAuthorizationService;
import com.campuswatch.module.incident.controller.vo.ExecuteRiskDecisionRequest;
import com.campuswatch.module.incident.controller.vo.ExecuteRiskDecisionResponse;
import com.campuswatch.module.incident.controller.vo.UpdatePrimaryWarningRequest;
import com.campuswatch.module.incident.dal.IncidentMapper;
import com.campuswatch.module.incident.dal.ReportAttachmentMapper;
import com.campuswatch.module.incident.dal.ReportIncidentLinkMapper;
import com.campuswatch.module.incident.dal.ReportSupplementMapper;
import com.campuswatch.module.incident.dal.RiskDecisionMapper;
import com.campuswatch.module.incident.dal.dataobject.IncidentDO;
import com.campuswatch.module.incident.dal.dataobject.IncidentSummaryRow;
import com.campuswatch.module.incident.dal.dataobject.RiskDecisionDO;
import com.campuswatch.module.incident.service.IncidentService;
import com.campuswatch.module.notice.service.NoticeLookupService;
import com.campuswatch.module.notice.service.NoticeLookupService.AdminNoticeSnapshot;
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
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionOperations;
import tools.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
class IncidentServiceTest {

    private static final UUID EAST_ID = UUID.fromString("11111111-1111-4111-8111-000000000001");
    private static final UUID ADMIN_ID = UUID.fromString("22222222-2222-4222-8222-000000000002");
    private static final UUID OTHER_ADMIN_ID =
            UUID.fromString("22222222-2222-4222-8222-000000000001");
    private static final UUID INCIDENT_ID = UUID.fromString("cccccccc-cccc-4ccc-8ccc-000000000001");
    private static final UUID DRAFT_ID = UUID.fromString("55555555-5555-4555-8555-000000000010");
    private static final UUID CONF_ID = UUID.fromString("77777777-7777-4777-8777-000000000010");
    private static final UUID RECEIPT_ID = UUID.fromString("88888888-8888-4888-8888-000000000010");
    private static final UUID GENERAL_NOTICE_ID =
            UUID.fromString("66666666-6666-4666-8666-000000000099");

    @Mock
    private IncidentMapper incidentMapper;

    @Mock
    private ReportIncidentLinkMapper linkMapper;

    @Mock
    private ReportAttachmentMapper attachmentMapper;

    @Mock
    private ReportSupplementMapper supplementMapper;

    @Mock
    private RiskDecisionMapper riskDecisionMapper;

    @Mock
    private ActionDraftService actionDraftService;

    @Mock
    private NoticeLookupService noticeLookupService;

    @Mock
    private CommandReceiptService commandReceiptService;

    @Mock
    private AuditTrailService auditTrailService;

    private IncidentService incidentService;
    private final Instant fixedNow = Instant.parse("2026-12-05T08:40:00Z");

    @BeforeEach
    void setUp() {
        incidentService =
                new IncidentService(
                        incidentMapper,
                        linkMapper,
                        attachmentMapper,
                        supplementMapper,
                        riskDecisionMapper,
                        actionDraftService,
                        noticeLookupService,
                        new IdentityAuthorizationService(null),
                        commandReceiptService,
                        auditTrailService,
                        TransactionOperations.withoutTransaction(),
                        new ObjectMapper(),
                        Clock.fixed(fixedNow, ZoneOffset.UTC));
    }

    @Test
    void primaryWarningRejectsGeneralNoticeKindWith422() {
        AuthenticatedActor admin = eastAdmin(ADMIN_ID);
        IncidentDO inc = sampleIncident(2L, null);
        when(incidentMapper.selectByIdForUpdate(INCIDENT_ID)).thenReturn(inc);
        when(noticeLookupService.findVisibleNoticeForAdmin(admin, GENERAL_NOTICE_ID))
                .thenReturn(Optional.of(new AdminNoticeSnapshot(GENERAL_NOTICE_ID, "GENERAL", "普通通知")));

        assertThatThrownBy(
                        () ->
                                incidentService.updatePrimaryWarning(
                                        admin,
                                        INCIDENT_ID,
                                        new UpdatePrimaryWarningRequest(
                                                GENERAL_NOTICE_ID, 2L, "误选普通通知"),
                                        "t-1"))
                .isInstanceOf(BizException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.VALIDATION_ERROR);
        verify(incidentMapper, never()).updatePrimaryWarning(any(), any(Long.class), any(), any());
    }

    @Test
    void executesRiskDecisionAndRecordsPreviousRiskAndConfirmation() {
        AuthenticatedActor admin = eastAdmin(ADMIN_ID);
        IncidentDO inc = sampleIncident(2L, "MEDIUM");
        when(incidentMapper.selectByIdForUpdate(INCIDENT_ID)).thenReturn(inc);
        when(actionDraftService.lockRiskConfirmationForExecution(CONF_ID))
                .thenReturn(Optional.of(sampleRiskConfirmation(ADMIN_ID, 2L, "HIGH")));
        when(commandReceiptService.findByActorOperationAndKey(ADMIN_ID, "DECIDE_INCIDENT_RISK", "k-1"))
                .thenReturn(Optional.empty());
        when(commandReceiptService.findByConfirmationId(CONF_ID)).thenReturn(Optional.empty());
        when(incidentMapper.updateCurrentRisk(INCIDENT_ID, 2L, "HIGH", fixedNow)).thenReturn(1);
        when(commandReceiptService.recordReceipt(
                        eq(ADMIN_ID),
                        eq("DECIDE_INCIDENT_RISK"),
                        eq("k-1"),
                        any(),
                        eq(CONF_ID),
                        any(),
                        any(),
                        eq(fixedNow)))
                .thenReturn(
                        new CommandReceiptRecord(
                                RECEIPT_ID,
                                ADMIN_ID,
                                "DECIDE_INCIDENT_RISK",
                                "k-1",
                                "dig",
                                CONF_ID,
                                UUID.randomUUID(),
                                "{}",
                                fixedNow));
        when(incidentMapper.selectSummaryById(INCIDENT_ID)).thenReturn(sampleSummaryRow("HIGH", 3L));

        ExecuteRiskDecisionResponse resp =
                incidentService.executeRiskDecision(
                        admin,
                        INCIDENT_ID,
                        new ExecuteRiskDecisionRequest(CONF_ID, 2L),
                        "k-1",
                        "t-2");

        assertThat(resp.replayed()).isFalse();
        assertThat(resp.decision().previousRisk()).isEqualTo("MEDIUM");
        assertThat(resp.decision().newRisk()).isEqualTo("HIGH");
        assertThat(resp.decision().confirmationId()).isEqualTo(CONF_ID);

        ArgumentCaptor<RiskDecisionDO> captor = ArgumentCaptor.forClass(RiskDecisionDO.class);
        verify(riskDecisionMapper).insertDecision(captor.capture());
        assertThat(captor.getValue().getPreviousRisk()).isEqualTo("MEDIUM");
        assertThat(captor.getValue().getNewRisk()).isEqualTo("HIGH");
        verify(actionDraftService).markDraftExecuted(DRAFT_ID, fixedNow);
    }

    @Test
    void rejectsStaleRiskConfirmationWhenIncidentVersionChanged() {
        AuthenticatedActor admin = eastAdmin(ADMIN_ID);
        // Incident already moved to version 3 while confirmation was taken at version 2
        when(incidentMapper.selectByIdForUpdate(INCIDENT_ID)).thenReturn(sampleIncident(3L, null));
        when(actionDraftService.lockRiskConfirmationForExecution(CONF_ID))
                .thenReturn(Optional.of(sampleRiskConfirmation(ADMIN_ID, 2L, "HIGH")));
        when(commandReceiptService.findByActorOperationAndKey(ADMIN_ID, "DECIDE_INCIDENT_RISK", "k-2"))
                .thenReturn(Optional.empty());
        when(commandReceiptService.findByConfirmationId(CONF_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(
                        () ->
                                incidentService.executeRiskDecision(
                                        admin,
                                        INCIDENT_ID,
                                        new ExecuteRiskDecisionRequest(CONF_ID, 2L),
                                        "k-2",
                                        "t-3"))
                .isInstanceOf(BizException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.STALE_CONFIRMATION);

        verify(riskDecisionMapper, never()).insertDecision(any());
    }

    @Test
    void rejectsForeignAdminConfirmationWith403AndMissingKeyWith422() {
        AuthenticatedActor otherAdmin = eastAdmin(OTHER_ADMIN_ID);
        assertThatThrownBy(
                        () ->
                                incidentService.executeRiskDecision(
                                        otherAdmin,
                                        INCIDENT_ID,
                                        new ExecuteRiskDecisionRequest(CONF_ID, 2L),
                                        "  ",
                                        "t-4"))
                .isInstanceOf(BizException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.VALIDATION_ERROR);

        when(incidentMapper.selectByIdForUpdate(INCIDENT_ID)).thenReturn(sampleIncident(2L, null));
        when(actionDraftService.lockRiskConfirmationForExecution(CONF_ID))
                .thenReturn(Optional.of(sampleRiskConfirmation(ADMIN_ID, 2L, "HIGH")));
        when(commandReceiptService.findByActorOperationAndKey(
                        OTHER_ADMIN_ID, "DECIDE_INCIDENT_RISK", "k-3"))
                .thenReturn(Optional.empty());
        when(commandReceiptService.findByConfirmationId(CONF_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(
                        () ->
                                incidentService.executeRiskDecision(
                                        otherAdmin,
                                        INCIDENT_ID,
                                        new ExecuteRiskDecisionRequest(CONF_ID, 2L),
                                        "k-3",
                                        "t-5"))
                .isInstanceOf(BizException.class)
                .extracting("code")
                .isEqualTo(ErrorCode.FORBIDDEN);
    }

    private static AuthenticatedActor eastAdmin(UUID id) {
        return new AuthenticatedActor(
                id,
                "admin.east",
                "李华（东校区值班管理员）",
                ActorRole.DUTY_ADMIN,
                EAST_ID,
                Set.of(EAST_ID),
                UUID.randomUUID(),
                Instant.parse("2026-12-06T08:00:00Z"));
    }

    private IncidentDO sampleIncident(long version, String risk) {
        IncidentDO inc = new IncidentDO();
        inc.setId(INCIDENT_ID);
        inc.setCampusId(EAST_ID);
        inc.setPhase("ACCEPTED");
        inc.setCurrentRisk(risk);
        inc.setAcceptedAt(fixedNow);
        inc.setAcceptedBy(ADMIN_ID);
        inc.setVersion(version);
        inc.setUpdatedAt(fixedNow);
        return inc;
    }

    private RiskConfirmationExecutionContext sampleRiskConfirmation(
            UUID actorId, long expectedVersion, String newRisk) {
        RiskDecisionDraftPayloadVO payload =
                new RiskDecisionDraftPayloadVO(
                        newRisk,
                        "积水漫过主通道台阶",
                        List.of(
                                new RiskBasisRefVO(
                                        null, "ART-2", "第2章 > 第2条", "2026.1", "防汛预案", "主通道警戒")),
                        "影响主出入口通行，升级为高风险");
        ReviewedRiskSnapshotVO snap =
                new ReviewedRiskSnapshotVO(
                        payload, INCIDENT_ID, EAST_ID, "ACCEPTED", "MEDIUM", expectedVersion);
        return new RiskConfirmationExecutionContext(
                CONF_ID,
                actorId,
                ActionDraftService.ACTION_SET_RISK_LEVEL,
                INCIDENT_ID,
                expectedVersion,
                DRAFT_ID,
                1,
                1,
                ActionDraftService.STATUS_CONFIRMED,
                "reviewed-digest",
                snap,
                fixedNow);
    }

    private IncidentSummaryRow sampleSummaryRow(String risk, long version) {
        IncidentSummaryRow row = new IncidentSummaryRow();
        row.setIncidentId(INCIDENT_ID);
        row.setCampusId(EAST_ID);
        row.setCampusCode("EAST");
        row.setCampusName("东校区");
        row.setLocationSummary("东门地下通道");
        row.setPhase("ACCEPTED");
        row.setCurrentRisk(risk);
        row.setAcceptedAt(fixedNow);
        row.setAcceptedBy(ADMIN_ID);
        row.setAcceptedByName("李华（东校区值班管理员）");
        row.setReportCount(2L);
        row.setRiskDecisionCount(2L);
        row.setVersion(version);
        return row;
    }
}
