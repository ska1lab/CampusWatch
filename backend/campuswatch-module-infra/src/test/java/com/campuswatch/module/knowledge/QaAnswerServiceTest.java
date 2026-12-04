package com.campuswatch.module.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.campuswatch.framework.common.error.BizException;
import com.campuswatch.framework.common.error.ErrorCode;
import com.campuswatch.framework.common.security.ActorRole;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.module.identity.service.CampusDirectoryService;
import com.campuswatch.module.identity.service.CampusSnapshot;
import com.campuswatch.module.knowledge.config.KnowledgeProperties;
import com.campuswatch.module.knowledge.controller.vo.CreateQaAnswerRequest;
import com.campuswatch.module.knowledge.controller.vo.CreateQaResolutionRequest;
import com.campuswatch.module.knowledge.dal.KbVectorStoreMapper;
import com.campuswatch.module.knowledge.dal.QaAnswerMapper;
import com.campuswatch.module.knowledge.dal.dataobject.KbSearchHitRow;
import com.campuswatch.module.knowledge.dal.dataobject.QaAnswerDO;
import com.campuswatch.module.knowledge.dal.dataobject.QaCitationViewRow;
import com.campuswatch.module.knowledge.dal.dataobject.QaResolutionViewRow;
import com.campuswatch.module.knowledge.service.KnowledgeEmbeddingPort;
import com.campuswatch.module.knowledge.service.QaAnswerService;
import com.campuswatch.module.knowledge.service.QaAnswerService.CreateQaAnswerResult;
import com.campuswatch.module.knowledge.service.QaAnswerStatus;
import com.campuswatch.module.knowledge.service.QaContextLookupPort;
import com.campuswatch.module.knowledge.service.QaGenerationException;
import com.campuswatch.module.knowledge.service.QaSynthesisPort;
import com.campuswatch.module.knowledge.service.QaSynthesisPort.QaSynthesisOutput;
import com.campuswatch.module.knowledge.service.QaSynthesisPort.SynthesizedCitation;
import com.campuswatch.module.knowledge.service.QaSynthesisPort.SynthesizedClaim;
import com.campuswatch.module.tracking.service.AuditTrailService;
import com.campuswatch.module.tracking.service.CommandReceiptService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import tools.jackson.databind.ObjectMapper;

class QaAnswerServiceTest {

    private static final UUID EAST_ID = UUID.fromString("11111111-1111-4111-8111-000000000001");
    private static final UUID WEST_ID = UUID.fromString("11111111-1111-4111-8111-000000000002");
    private static final UUID STUDENT_ID = UUID.fromString("22222222-2222-4222-8222-000000000004");
    private static final UUID ADMIN_EAST_ID = UUID.fromString("22222222-2222-4222-8222-000000000002");
    private static final Instant FIXED_NOW = Instant.parse("2026-12-05T08:15:00Z");

    private QaAnswerMapper qaAnswerMapper;
    private KbVectorStoreMapper vectorStoreMapper;
    private KnowledgeEmbeddingPort embeddingPort;
    private QaSynthesisPort synthesisPort;
    private QaContextLookupPort contextLookupPort;
    private CampusDirectoryService campusDirectoryService;
    private CommandReceiptService commandReceiptService;
    private AuditTrailService auditTrailService;
    private QaAnswerService service;
    private AtomicReference<QaAnswerDO> storedAnswer;

    @BeforeEach
    void setUp() {
        qaAnswerMapper = mock(QaAnswerMapper.class);
        vectorStoreMapper = mock(KbVectorStoreMapper.class);
        embeddingPort = mock(KnowledgeEmbeddingPort.class);
        synthesisPort = mock(QaSynthesisPort.class);
        contextLookupPort = mock(QaContextLookupPort.class);
        campusDirectoryService = mock(CampusDirectoryService.class);
        commandReceiptService = mock(CommandReceiptService.class);
        auditTrailService = mock(AuditTrailService.class);

        when(campusDirectoryService.listAllCampusSnapshots())
                .thenReturn(
                        List.of(
                                new CampusSnapshot(EAST_ID, "EAST", "东校区", "Asia/Shanghai", 1L),
                                new CampusSnapshot(WEST_ID, "WEST", "西校区", "Asia/Shanghai", 1L)));
        when(embeddingPort.embed(any())).thenReturn(new float[] {1.0f, 0.0f});
        when(commandReceiptService.findByActorOperationAndKey(any(), any(), any()))
                .thenReturn(Optional.empty());

        storedAnswer = new AtomicReference<>();
        when(qaAnswerMapper.insertAnswer(any()))
                .thenAnswer(
                        inv -> {
                            storedAnswer.set(inv.getArgument(0));
                            return 1;
                        });
        when(qaAnswerMapper.selectAnswerById(any()))
                .thenAnswer(
                        inv -> {
                            QaAnswerDO row = storedAnswer.get();
                            return row != null && row.getId().equals(inv.getArgument(0)) ? row : null;
                        });
        when(qaAnswerMapper.selectCitationsByAnswerId(any())).thenReturn(List.of());
        when(qaAnswerMapper.selectResolutionsByAnswerId(any())).thenReturn(List.of());

        PlatformTransactionManager txManager =
                new PlatformTransactionManager() {
                    @Override
                    public TransactionStatus getTransaction(TransactionDefinition definition) {
                        return new SimpleTransactionStatus();
                    }

                    @Override
                    public void commit(TransactionStatus status) {}

                    @Override
                    public void rollback(TransactionStatus status) {}
                };

        service =
                new QaAnswerService(
                        qaAnswerMapper,
                        vectorStoreMapper,
                        embeddingPort,
                        synthesisPort,
                        contextLookupPort,
                        campusDirectoryService,
                        commandReceiptService,
                        auditTrailService,
                        new KnowledgeProperties(),
                        new ObjectMapper(),
                        txManager,
                        Clock.fixed(FIXED_NOW, ZoneOffset.UTC));
    }

    @Test
    void asksOnlyForCampusWhenStudentOmitsCampusAndQuestionDoesNotSpecifyOne() {
        AuthenticatedActor student = studentActor();
        CreateQaAnswerResult result =
                service.createAnswer(
                        student,
                        new CreateQaAnswerRequest(
                                "暴雨积水应该如何处置？", null, null, null, null, null, 6, null),
                        null,
                        "trace-1");

        assertThat(result.replayed()).isFalse();
        assertThat(result.answer().status()).isEqualTo("NEEDS_CLARIFICATION");
        assertThat(result.answer().missingFacts()).hasSize(1);
        assertThat(result.answer().missingFacts().get(0).field()).isEqualTo("campusId");
        assertThat(result.answer().citations()).isEmpty();
        verify(vectorStoreMapper, never()).searchActiveClauses(any(), any(), any(), any(), anyInt());
        verify(synthesisPort, never()).synthesize(any());
    }

    @Test
    void downgradesToInsufficientEvidenceWhenSynthesisHallucinatesUnknownCitationIds() {
        AuthenticatedActor student = studentActor();
        KbSearchHitRow realRow = sampleHitRow();
        when(vectorStoreMapper.searchActiveClauses(any(), eq(List.of(EAST_ID)), any(), any(), anyInt()))
                .thenReturn(List.of(realRow));

        UUID hallucinatedChunk = UUID.randomUUID();
        UUID hallucinatedClause = UUID.randomUUID();
        when(synthesisPort.synthesize(any()))
                .thenReturn(
                        new QaSynthesisOutput(
                                QaAnswerStatus.ANSWERED,
                                "凭空编造的结论",
                                List.of(
                                        new SynthesizedClaim(
                                                1,
                                                "凭空编造的陈述",
                                                true,
                                                "SUPPORTED",
                                                List.of(
                                                        new SynthesizedCitation(
                                                                hallucinatedChunk,
                                                                hallucinatedClause,
                                                                0,
                                                                10,
                                                                "不存在的条款",
                                                                null)))),
                                List.of(),
                                null,
                                List.of(),
                                "mock-llm",
                                "qa-grounded-v1",
                                50,
                                20));

        CreateQaAnswerResult result =
                service.createAnswer(
                        student,
                        new CreateQaAnswerRequest(
                                "东校区积水怎么处置？", EAST_ID, "GENERAL", null, null, null, 6, null),
                        null,
                        "trace-2");

        assertThat(result.answer().status()).isEqualTo("INSUFFICIENT_EVIDENCE");
        assertThat(result.answer().citations()).isEmpty();
        assertThat(result.answer().claims()).isEmpty();
    }

    @Test
    void persistsFailedAnswerAndAuditAttemptWhenSynthesisTimesOut() {
        AuthenticatedActor student = studentActor();
        when(vectorStoreMapper.searchActiveClauses(any(), eq(List.of(EAST_ID)), any(), any(), anyInt()))
                .thenReturn(List.of(sampleHitRow()));
        when(synthesisPort.synthesize(any()))
                .thenThrow(new QaGenerationException(ErrorCode.LLM_TIMEOUT, "模型响应超时"));

        CreateQaAnswerResult result =
                service.createAnswer(
                        student,
                        new CreateQaAnswerRequest(
                                "东校区积水怎么处置？", EAST_ID, "GENERAL", null, null, null, 6, null),
                        null,
                        "trace-timeout");

        assertThat(result.answer().status()).isEqualTo("FAILED");
        assertThat(result.answer().errorCode()).isEqualTo(ErrorCode.LLM_TIMEOUT);
        assertThat(result.answer().errorMessage()).contains("超时");
        verify(auditTrailService)
                .recordAttempt(
                        eq("trace-timeout"),
                        eq(STUDENT_ID),
                        eq(EAST_ID),
                        eq(QaAnswerService.OP_CREATE_QA_ANSWER),
                        any(),
                        eq(null),
                        eq("FAILED"),
                        eq(ErrorCode.LLM_TIMEOUT));
    }

    @Test
    void createResolutionRejectsNonAdminNonConflictAndUncitedClauseVersion() {
        UUID answerId = UUID.randomUUID();
        UUID citedClauseId = UUID.randomUUID();

        QaAnswerDO conflictRow = new QaAnswerDO();
        conflictRow.setId(answerId);
        conflictRow.setAskerId(ADMIN_EAST_ID);
        conflictRow.setContextType("GENERAL");
        conflictRow.setCampusId(EAST_ID);
        conflictRow.setStatus("CONFLICT");
        conflictRow.setQuestion("断电冲突");
        conflictRow.setRetrievedAt(FIXED_NOW);
        conflictRow.setCreatedAt(FIXED_NOW);
        storedAnswer.set(conflictRow);

        QaCitationViewRow citRow = new QaCitationViewRow();
        citRow.setCitationId(UUID.randomUUID());
        citRow.setClaimNo(1);
        citRow.setClauseVersionId(citedClauseId);
        when(qaAnswerMapper.selectCitationsByAnswerId(answerId)).thenReturn(List.of(citRow));

        // 1. Non-admin -> 403
        assertThatThrownBy(
                        () ->
                                service.createResolution(
                                        studentActor(),
                                        answerId,
                                        new CreateQaResolutionRequest(
                                                List.of(citedClauseId), "学生不能采信"),
                                        null,
                                        "trace-r1"))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getHttpStatus()).isEqualTo(403));

        // 2. Uncited clauseVersionId -> 422
        assertThatThrownBy(
                        () ->
                                service.createResolution(
                                        adminEastActor(),
                                        answerId,
                                        new CreateQaResolutionRequest(
                                                List.of(UUID.randomUUID()), "引用了无关条款"),
                                        null,
                                        "trace-r2"))
                .isInstanceOf(BizException.class)
                .satisfies(ex -> assertThat(((BizException) ex).getHttpStatus()).isEqualTo(422));

        // 3. Valid admin resolution succeeds and preserves original answer
        when(qaAnswerMapper.selectResolutionById(any()))
                .thenAnswer(
                        inv -> {
                            QaResolutionViewRow row = new QaResolutionViewRow();
                            row.setId(inv.getArgument(0));
                            row.setAnswerId(answerId);
                            row.setAdminId(ADMIN_EAST_ID);
                            row.setAdminDisplayName("李华");
                            row.setCitedClauseVersionIds("[\"" + citedClauseId + "\"]");
                            row.setReason("采信实验室补充规定");
                            row.setDecidedAt(FIXED_NOW);
                            return row;
                        });
        var resolutionResult =
                service.createResolution(
                        adminEastActor(),
                        answerId,
                        new CreateQaResolutionRequest(List.of(citedClauseId), "采信实验室补充规定"),
                        "res-key-1",
                        "trace-r3");
        assertThat(resolutionResult.replayed()).isFalse();
        assertThat(resolutionResult.resolution().adoptedClauseVersionIds())
                .containsExactly(citedClauseId);
        assertThat(conflictRow.getStatus()).isEqualTo("CONFLICT");

        // 4. Non-conflict answer -> 409 QA_RESOLUTION_NOT_APPLICABLE
        conflictRow.setStatus("ANSWERED");
        assertThatThrownBy(
                        () ->
                                service.createResolution(
                                        adminEastActor(),
                                        answerId,
                                        new CreateQaResolutionRequest(
                                                List.of(citedClauseId), "尝试对非冲突回答采信"),
                                        null,
                                        "trace-r4"))
                .isInstanceOf(BizException.class)
                .satisfies(
                        ex -> {
                            BizException biz = (BizException) ex;
                            assertThat(biz.getHttpStatus()).isEqualTo(409);
                            assertThat(biz.getCode())
                                    .isEqualTo(ErrorCode.QA_RESOLUTION_NOT_APPLICABLE);
                        });
    }

    private static AuthenticatedActor studentActor() {
        return new AuthenticatedActor(
                STUDENT_ID,
                "student.east1",
                "张同学",
                ActorRole.STUDENT_STAFF,
                EAST_ID,
                Set.of(),
                UUID.randomUUID(),
                FIXED_NOW.plusSeconds(3600));
    }

    private static AuthenticatedActor adminEastActor() {
        return new AuthenticatedActor(
                ADMIN_EAST_ID,
                "admin.east",
                "李华",
                ActorRole.DUTY_ADMIN,
                EAST_ID,
                Set.of(EAST_ID),
                UUID.randomUUID(),
                FIXED_NOW.plusSeconds(3600));
    }

    private static KbSearchHitRow sampleHitRow() {
        KbSearchHitRow row = new KbSearchHitRow();
        row.setChunkId(UUID.randomUUID());
        row.setClauseVersionId(UUID.randomUUID());
        row.setClauseId(UUID.randomUUID());
        row.setClauseKey("ART-1");
        row.setVersionId(UUID.randomUUID());
        row.setEdition("2026.1");
        row.setSourceId(UUID.randomUUID());
        row.setSourceCode("FLOOD-EAST-PLAN");
        row.setSourceTitle("东校区暴雨防汛应急预案");
        row.setPublisher("校园安全保卫处");
        row.setLocator("第1章 > 第1条");
        row.setClauseTitle("第1条 预警颜色与事件定级分离");
        row.setChunkContent("预警颜色不能直接替代事件风险等级。");
        row.setStartOffset(0);
        row.setEndOffset(17);
        row.setScore(0.85);
        return row;
    }
}
