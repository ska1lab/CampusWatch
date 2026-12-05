package com.campuswatch.module.assistance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.campuswatch.framework.common.error.ErrorCode;
import com.campuswatch.framework.common.security.ActorRole;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.web.json.JsonCodec;
import com.campuswatch.module.assistance.config.AssistantProperties;
import com.campuswatch.module.assistance.controller.vo.AssistantRunResponse;
import com.campuswatch.module.assistance.controller.vo.CreateAssistantRunRequest;
import com.campuswatch.module.assistance.dal.AssistantRunMapper;
import com.campuswatch.module.assistance.dal.AssistantToolCallMapper;
import com.campuswatch.module.assistance.service.AssistantExecutionException;
import com.campuswatch.module.assistance.service.AssistantOrchestrationPort;
import com.campuswatch.module.assistance.service.AssistantReadOnlyTools;
import com.campuswatch.module.assistance.service.AssistantRunService;
import com.campuswatch.module.assistance.service.AssistantRunService.CreateAssistantRunResult;
import com.campuswatch.module.assistance.service.AssistantRunStatus;
import com.campuswatch.module.assistance.service.DeterministicAssistantAdapter;
import com.campuswatch.module.confirmation.controller.vo.ActionDraftResponse;
import com.campuswatch.module.confirmation.controller.vo.TaskDispatchDraftPayloadVO;
import com.campuswatch.module.confirmation.controller.vo.TaskDraftItemVO;
import com.campuswatch.module.confirmation.service.ActionDraftService;
import com.campuswatch.module.identity.controller.vo.CampusResponderListResponse;
import com.campuswatch.module.identity.controller.vo.CampusResponderVO;
import com.campuswatch.module.incident.controller.vo.IncidentDetailResponse;
import com.campuswatch.module.incident.controller.vo.IncidentLinkedReportVO;
import com.campuswatch.module.incident.controller.vo.ReportDetailResponse;
import com.campuswatch.module.knowledge.controller.vo.KnowledgeSearchHitVO;
import com.campuswatch.module.knowledge.controller.vo.KnowledgeSearchResponse;
import com.campuswatch.module.tracking.service.AuditTrailService;
import com.campuswatch.module.tracking.service.CommandReceiptService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionOperations;
import tools.jackson.databind.ObjectMapper;

class AssistantRunServiceTest {

    private static final UUID EAST_ID = UUID.fromString("11111111-1111-4111-8111-000000000001");
    private static final UUID ADMIN_ID = UUID.fromString("22222222-2222-4222-8222-000000000002");
    private static final UUID STUDENT_ID = UUID.fromString("22222222-2222-4222-8222-000000000004");
    private static final UUID RESP1_ID = UUID.fromString("22222222-2222-4222-8222-000000000007");
    private static final UUID RESP2_ID = UUID.fromString("22222222-2222-4222-8222-000000000008");
    private static final UUID OUT_OF_SCOPE_RESP =
            UUID.fromString("22222222-2222-4222-8222-000000000009");
    private static final UUID INCIDENT_ID = UUID.fromString("cccccccc-cccc-4ccc-8ccc-000000000001");
    private static final UUID REPORT_ID = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-000000000001");
    private static final UUID CLAUSE_VER_ID = UUID.fromString("66666666-6666-4666-8666-000000000002");
    private static final Instant NOW = Instant.parse("2026-12-05T09:00:00Z");

    private AssistantRunMapper runMapper;
    private AssistantToolCallMapper toolCallMapper;
    private AssistantReadOnlyTools readOnlyTools;
    private ActionDraftService actionDraftService;
    private CommandReceiptService commandReceiptService;
    private AuditTrailService auditTrailService;
    private TransactionOperations txOps;
    private AssistantProperties props;
    private JsonCodec jsonCodec;
    private Clock clock;

    @BeforeEach
    void setUp() {
        runMapper = mock(AssistantRunMapper.class);
        toolCallMapper = mock(AssistantToolCallMapper.class);
        readOnlyTools = mock(AssistantReadOnlyTools.class);
        actionDraftService = mock(ActionDraftService.class);
        commandReceiptService = mock(CommandReceiptService.class);
        auditTrailService = mock(AuditTrailService.class);
        txOps =
                new TransactionOperations() {
                    @Override
                    public <T> T execute(TransactionCallback<T> action) {
                        return action.doInTransaction(null);
                    }
                };
        props = new AssistantProperties();
        jsonCodec = new JsonCodec(new ObjectMapper());
        clock = Clock.fixed(NOW, ZoneOffset.UTC);
    }

    @Test
    void preservesVerifiedMaterialsAndFailureStepOnToolTimeoutForManualTakeover() {
        AssistantRunService service =
                new AssistantRunService(
                        runMapper,
                        toolCallMapper,
                        readOnlyTools,
                        new DeterministicAssistantAdapter(props),
                        actionDraftService,
                        commandReceiptService,
                        auditTrailService,
                        txOps,
                        props,
                        jsonCodec,
                        clock);

        AuthenticatedActor admin = adminActor();
        when(readOnlyTools.getIncidentSummary(admin, INCIDENT_ID)).thenReturn(sampleFloodIncident());
        when(readOnlyTools.searchActiveClauses(eq(admin), any(), eq(EAST_ID), eq(4)))
                .thenThrow(
                        new AssistantExecutionException(
                                AssistantReadOnlyTools.TOOL_SEARCH_ACTIVE_CLAUSES,
                                ErrorCode.TOOL_TIMEOUT,
                                "检索超时"));

        CreateAssistantRunResult res =
                service.createRun(
                        admin,
                        new CreateAssistantRunRequest(
                                "INCIDENT", INCIDENT_ID, "DRAFT_TASKS", "拟定积水处置任务", null, null),
                        null,
                        "trace-timeout");

        AssistantRunResponse run = res.run();
        assertThat(run.status()).isEqualTo("FAILED");
        assertThat(run.failureStep()).isEqualTo("search_active_clauses");
        assertThat(run.errorCode()).isEqualTo(ErrorCode.TOOL_TIMEOUT);
        assertThat(run.verifiedMaterials()).hasSize(1);
        assertThat(run.verifiedMaterials().get(0).kind()).isEqualTo("INCIDENT_SUMMARY");
        assertThat(run.toolCalls()).hasSize(2);
        assertThat(run.toolCalls().get(0).outcome()).isEqualTo("SUCCEEDED");
        assertThat(run.toolCalls().get(1).outcome()).isEqualTo("FAILED");
        assertThat(run.generatedDraftIds()).isEmpty();
        verify(actionDraftService, never())
                .createAssistantDraft(any(), any(), any(), any(), any(), any(), any(), any());
        verify(auditTrailService)
                .recordAttempt(
                        eq("trace-timeout"),
                        eq(ADMIN_ID),
                        eq(EAST_ID),
                        eq(AssistantRunService.OP_CREATE_ASSISTANT_RUN),
                        eq(INCIDENT_ID),
                        eq(null),
                        eq("FAILED"),
                        eq(ErrorCode.TOOL_TIMEOUT));
    }

    @Test
    void blocksOutOfScopeResponderSuggestedByOrchestratorAndCreatesZeroDrafts() {
        AssistantOrchestrationPort roguePort =
                input ->
                        new AssistantOrchestrationPort.SynthesisOutput(
                                AssistantRunStatus.COMPLETED,
                                "建议跨校派发",
                                List.of(),
                                null,
                                new TaskDispatchDraftPayloadVO(
                                        "note",
                                        List.of(
                                                new TaskDraftItemVO(
                                                        "item-1",
                                                        "NEW",
                                                        "封控",
                                                        "封控要求",
                                                        true,
                                                        OUT_OF_SCOPE_RESP,
                                                        "照片"))),
                                List.of(),
                                "mock-llm",
                                "v1",
                                20,
                                20);

        AssistantRunService service =
                new AssistantRunService(
                        runMapper,
                        toolCallMapper,
                        readOnlyTools,
                        roguePort,
                        actionDraftService,
                        commandReceiptService,
                        auditTrailService,
                        txOps,
                        props,
                        jsonCodec,
                        clock);

        AuthenticatedActor admin = adminActor();
        when(readOnlyTools.getIncidentSummary(admin, INCIDENT_ID)).thenReturn(sampleFloodIncident());
        when(readOnlyTools.searchActiveClauses(eq(admin), any(), eq(EAST_ID), eq(4)))
                .thenReturn(new KnowledgeSearchResponse("q", NOW, List.of(EAST_ID), 0, List.of()));
        when(readOnlyTools.listCampusResponders(admin, EAST_ID))
                .thenReturn(sampleEastResponders());

        CreateAssistantRunResult res =
                service.createRun(
                        admin,
                        new CreateAssistantRunRequest(
                                "INCIDENT", INCIDENT_ID, "DRAFT_TASKS", "拟定任务", null, null),
                        null,
                        "trace-rogue");

        assertThat(res.run().status()).isEqualTo("FAILED");
        assertThat(res.run().errorCode()).isEqualTo(ErrorCode.LLM_PROVIDER_ERROR);
        assertThat(res.run().generatedDraftIds()).isEmpty();
        verify(actionDraftService, never())
                .createAssistantDraft(any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void studentReportFollowUpAsksTargetedFireFactsWithoutAccessingOtherDomains() {
        AssistantRunService service =
                new AssistantRunService(
                        runMapper,
                        toolCallMapper,
                        readOnlyTools,
                        new DeterministicAssistantAdapter(props),
                        actionDraftService,
                        commandReceiptService,
                        auditTrailService,
                        txOps,
                        props,
                        jsonCodec,
                        clock);

        AuthenticatedActor student =
                new AuthenticatedActor(
                        STUDENT_ID,
                        "student.east1",
                        "陈晨",
                        ActorRole.STUDENT_STAFF,
                        EAST_ID,
                        Set.of(),
                        UUID.randomUUID(),
                        NOW.plusSeconds(3600));
        ReportDetailResponse fireReport =
                new ReportDetailResponse(
                        REPORT_ID,
                        STUDENT_ID,
                        "陈晨",
                        EAST_ID,
                        "EAST",
                        "东校区",
                        "教学楼附近",
                        "闻到明显焦糊味，不确定是不是着火了，没有拍照片。",
                        null,
                        "2026-12-05T08:50:00Z",
                        null,
                        "PENDING_REVIEW",
                        null,
                        null,
                        null,
                        null,
                        null,
                        List.of(),
                        List.of(),
                        1L);
        when(readOnlyTools.getReportSummary(student, REPORT_ID)).thenReturn(fireReport);

        CreateAssistantRunResult res =
                service.createRun(
                        student,
                        new CreateAssistantRunRequest(
                                "REPORT", REPORT_ID, "REPORT_FOLLOW_UP", "", null, Map.of()),
                        null,
                        "trace-fire");

        assertThat(res.run().status()).isEqualTo("NEEDS_CLARIFICATION");
        assertThat(res.run().missingFacts()).isNotEmpty();
        assertThat(res.run().missingFacts().stream().map(m -> m.field()))
                .contains("visibleFlameOrSmoke");
        assertThat(res.run().toolCalls()).hasSize(1);
        assertThat(res.run().toolCalls().get(0).toolName()).isEqualTo("get_report_summary");
        verify(readOnlyTools, never()).getIncidentSummary(any(), any());
        verify(readOnlyTools, never()).listCampusResponders(any(), any());
    }

    @Test
    void draftTasksSelectsEligibleRespondersAndPersistsGroundedDraftCitations() {
        AssistantRunService service =
                new AssistantRunService(
                        runMapper,
                        toolCallMapper,
                        readOnlyTools,
                        new DeterministicAssistantAdapter(props),
                        actionDraftService,
                        commandReceiptService,
                        auditTrailService,
                        txOps,
                        props,
                        jsonCodec,
                        clock);

        AuthenticatedActor admin = adminActor();
        when(readOnlyTools.getIncidentSummary(admin, INCIDENT_ID)).thenReturn(sampleFloodIncident());
        KnowledgeSearchHitVO hit =
                new KnowledgeSearchHitVO(
                        UUID.randomUUID(),
                        CLAUSE_VER_ID,
                        UUID.randomUUID(),
                        "ART-2",
                        UUID.randomUUID(),
                        "2026.1",
                        UUID.randomUUID(),
                        "FLOOD-EAST",
                        "东校区暴雨防汛应急预案",
                        "保卫处",
                        "第2章 > 第2条",
                        "积水警戒与抽排",
                        "设置警戒线与移动抽水泵清淤抽排",
                        0,
                        15,
                        0.92,
                        "SPECIFIC_CAMPUSES",
                        List.of(),
                        NOW.minusSeconds(3600),
                        null,
                        UUID.randomUUID());
        when(readOnlyTools.searchActiveClauses(eq(admin), any(), eq(EAST_ID), eq(4)))
                .thenReturn(new KnowledgeSearchResponse("积水", NOW, List.of(EAST_ID), 1, List.of(hit)));
        when(readOnlyTools.listCampusResponders(admin, EAST_ID))
                .thenReturn(sampleEastResponders());
        UUID createdDraftId = UUID.randomUUID();
        when(actionDraftService.createAssistantDraft(
                        eq(admin),
                        any(),
                        eq(ActionDraftService.ACTION_DISPATCH_TASKS),
                        eq(INCIDENT_ID),
                        any(),
                        any(),
                        any(),
                        any()))
                .thenReturn(
                        new ActionDraftResponse(
                                createdDraftId,
                                "ASSISTANT",
                                "DISPATCH_TASKS",
                                INCIDENT_ID,
                                "DRAFT",
                                1,
                                ADMIN_ID,
                                "2026-12-05T09:00:00Z",
                                "2026-12-05T09:00:00Z",
                                null,
                                List.of(),
                                null,
                                null));

        CreateAssistantRunResult res =
                service.createRun(
                        admin,
                        new CreateAssistantRunRequest(
                                "INCIDENT", INCIDENT_ID, "DRAFT_TASKS", "生成两项防汛任务", null, null),
                        null,
                        "trace-tasks");

        assertThat(res.run().status()).isEqualTo("COMPLETED");
        assertThat(res.run().generatedDraftIds()).containsExactly(createdDraftId);
        assertThat(res.run().toolCalls()).hasSize(3);
        assertThat(res.run().toolCalls().stream().map(t -> t.toolName()))
                .containsExactly(
                        "get_incident_summary", "search_active_clauses", "list_campus_responders");
    }

    private static AuthenticatedActor adminActor() {
        return new AuthenticatedActor(
                ADMIN_ID,
                "admin.east",
                "李华",
                ActorRole.DUTY_ADMIN,
                EAST_ID,
                Set.of(EAST_ID),
                UUID.randomUUID(),
                NOW.plusSeconds(3600));
    }

    private static IncidentDetailResponse sampleFloodIncident() {
        return new IncidentDetailResponse(
                INCIDENT_ID,
                EAST_ID,
                "EAST",
                "东校区",
                "东校区东门地下通道北侧入口",
                "ACCEPTED",
                "HIGH",
                null,
                "2026-12-05T08:35:00Z",
                ADMIN_ID,
                "李华",
                REPORT_ID,
                "2026-12-05T08:30:00Z",
                null,
                null,
                3L,
                List.of(
                        new IncidentLinkedReportVO(
                                UUID.randomUUID(),
                                REPORT_ID,
                                STUDENT_ID,
                                "陈晨",
                                "东校区东门地下通道北侧入口",
                                "暴雨导致东门地下通道积水漫过脚踝，影响师生通行。",
                                null,
                                "2026-12-05T08:30:00Z",
                                null,
                                null,
                                null,
                                "2026-12-05T08:35:00Z",
                                "核实受理",
                                List.of(),
                                List.of())),
                List.of());
    }

    private static CampusResponderListResponse sampleEastResponders() {
        return new CampusResponderListResponse(
                EAST_ID,
                "EAST",
                "东校区",
                1L,
                List.of(
                        new CampusResponderVO(RESP1_ID, "responder.east1", "赵强", EAST_ID, true),
                        new CampusResponderVO(RESP2_ID, "responder.east2", "孙伟", EAST_ID, true)));
    }
}
