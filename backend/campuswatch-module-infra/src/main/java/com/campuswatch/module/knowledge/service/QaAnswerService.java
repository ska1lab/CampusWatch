package com.campuswatch.module.knowledge.service;

import com.campuswatch.framework.common.error.BizException;
import com.campuswatch.framework.common.error.ErrorCode;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.common.security.TokenDigester;
import com.campuswatch.module.identity.service.CampusDirectoryService;
import com.campuswatch.module.identity.service.CampusSnapshot;
import com.campuswatch.module.knowledge.config.KnowledgeProperties;
import com.campuswatch.module.knowledge.controller.vo.CreateQaAnswerRequest;
import com.campuswatch.module.knowledge.controller.vo.CreateQaResolutionRequest;
import com.campuswatch.module.knowledge.controller.vo.QaAnswerResponse;
import com.campuswatch.module.knowledge.controller.vo.QaCitationVO;
import com.campuswatch.module.knowledge.controller.vo.QaClaimVO;
import com.campuswatch.module.knowledge.controller.vo.QaConflictGroupVO;
import com.campuswatch.module.knowledge.controller.vo.QaMissingFactVO;
import com.campuswatch.module.knowledge.controller.vo.QaResolutionVO;
import com.campuswatch.module.knowledge.controller.vo.QaUsageVO;
import com.campuswatch.module.knowledge.dal.KbVectorStoreMapper;
import com.campuswatch.module.knowledge.dal.QaAnswerMapper;
import com.campuswatch.module.knowledge.dal.dataobject.KbSearchHitRow;
import com.campuswatch.module.knowledge.dal.dataobject.QaAnswerDO;
import com.campuswatch.module.knowledge.dal.dataobject.QaCitationDO;
import com.campuswatch.module.knowledge.dal.dataobject.QaCitationViewRow;
import com.campuswatch.module.knowledge.dal.dataobject.QaResolutionDO;
import com.campuswatch.module.knowledge.dal.dataobject.QaResolutionViewRow;
import com.campuswatch.module.knowledge.service.QaContextLookupPort.IncidentContextSnapshot;
import com.campuswatch.module.knowledge.service.QaContextLookupPort.ReportContextSnapshot;
import com.campuswatch.module.knowledge.service.QaSynthesisPort.QaSynthesisInput;
import com.campuswatch.module.knowledge.service.QaSynthesisPort.QaSynthesisOutput;
import com.campuswatch.module.knowledge.service.QaSynthesisPort.RetrievedClauseCandidate;
import com.campuswatch.module.knowledge.service.QaSynthesisPort.SynthesizedCitation;
import com.campuswatch.module.knowledge.service.QaSynthesisPort.SynthesizedClaim;
import com.campuswatch.module.tracking.service.AuditTrailService;
import com.campuswatch.module.tracking.service.CommandReceiptRecord;
import com.campuswatch.module.tracking.service.CommandReceiptService;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Application service for S05 grounded QA: scope- and validity-filtered retrieval, missing-fact
 * clarification, evidence-gap detection, active-clause conflict preservation, idempotent answer
 * persistence for SSE/JSON recovery, and admin conflict resolution.
 */
@Service
public class QaAnswerService {

    public static final String OP_CREATE_QA_ANSWER = "CREATE_QA_ANSWER";
    public static final String OP_CREATE_QA_RESOLUTION = "CREATE_QA_RESOLUTION";

    private static final List<String> UNKNOWN_CAMPUS_MARKERS =
            List.of("不知道哪个校区", "不清楚哪个校区", "校区不明", "哪个校区不清楚", "地点不明", "位置不明");

    private static final List<String> UNKNOWN_LOCATION_MARKERS =
            List.of("地点不明", "位置不明", "不知道哪栋", "不清楚哪栋", "哪栋楼不清楚", "楼层不明", "具体位置不明");

    private final QaAnswerMapper qaAnswerMapper;
    private final KbVectorStoreMapper kbVectorStoreMapper;
    private final KnowledgeEmbeddingPort embeddingPort;
    private final QaSynthesisPort synthesisPort;
    private final QaContextLookupPort contextLookupPort;
    private final CampusDirectoryService campusDirectoryService;
    private final CommandReceiptService commandReceiptService;
    private final AuditTrailService auditTrailService;
    private final KnowledgeProperties properties;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public QaAnswerService(
            QaAnswerMapper qaAnswerMapper,
            KbVectorStoreMapper kbVectorStoreMapper,
            KnowledgeEmbeddingPort embeddingPort,
            QaSynthesisPort synthesisPort,
            QaContextLookupPort contextLookupPort,
            CampusDirectoryService campusDirectoryService,
            CommandReceiptService commandReceiptService,
            AuditTrailService auditTrailService,
            KnowledgeProperties properties,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager,
            Clock clock) {
        this.qaAnswerMapper = qaAnswerMapper;
        this.kbVectorStoreMapper = kbVectorStoreMapper;
        this.embeddingPort = embeddingPort;
        this.synthesisPort = synthesisPort;
        this.contextLookupPort = contextLookupPort;
        this.campusDirectoryService = campusDirectoryService;
        this.commandReceiptService = commandReceiptService;
        this.auditTrailService = auditTrailService;
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    public record CreateQaAnswerResult(QaAnswerResponse answer, boolean replayed) {}

    public record CreateQaResolutionResult(QaResolutionVO resolution, boolean replayed) {}

    public CreateQaAnswerResult createAnswer(
            AuthenticatedActor actor,
            CreateQaAnswerRequest request,
            String idempotencyKey,
            String traceId) {
        if (actor == null) {
            throw BizException.unauthenticated("未检测到有效登录会话");
        }
        String question = request.question() == null ? "" : request.question().trim();
        if (question.isEmpty() || question.length() > 2000) {
            throw BizException.validationError("问题不能为空且长度不能超过 2000 字符");
        }
        int topK = request.topK() == null ? 6 : request.topK();
        if (topK < 1 || topK > 12) {
            throw BizException.validationError("topK 须在 1–12 之间");
        }
        String normalizedKey = normalizeIdempotencyKey(idempotencyKey);
        QaContextType contextType = parseContextType(request.contextType());
        if (contextType == QaContextType.GENERAL && request.contextId() != null) {
            throw BizException.validationError("contextType 为 GENERAL 时不得携带 contextId");
        }
        if (contextType != QaContextType.GENERAL && request.contextId() == null) {
            throw BizException.validationError("contextType 为 " + contextType + " 时必须提供 contextId");
        }

        Map<String, String> supplementFacts = sanitizeSupplementFacts(request.supplementFacts());

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        Instant retrievedAt;
        if (request.asOf() != null) {
            if (!actor.isDutyAdmin()) {
                throw BizException.forbidden("仅值班管理员可指定历史检索时点 asOf");
            }
            retrievedAt = request.asOf().truncatedTo(ChronoUnit.MICROS);
        } else {
            retrievedAt = now;
        }

        // Validate authorized context (INCIDENT / REPORT) and parentAnswer
        Map<UUID, CampusSnapshot> campusById = loadAllCampusMap();
        UUID contextCampusId = resolveAndValidateContextCampus(actor, contextType, request.contextId());

        QaAnswerDO parentAnswer = null;
        if (request.parentAnswerId() != null) {
            parentAnswer = qaAnswerMapper.selectAnswerById(request.parentAnswerId());
            if (parentAnswer == null || !canViewAnswer(actor, parentAnswer)) {
                throw BizException.notFound("引用的前序问答不存在或无权访问");
            }
        }

        UUID explicitCampusId = request.campusId();
        if (explicitCampusId != null) {
            validateExplicitCampusAccess(actor, explicitCampusId, campusById);
            if (contextCampusId != null && !explicitCampusId.equals(contextCampusId)) {
                throw BizException.validationError("指定的 campusId 与关联事件或上报的发生校区不一致");
            }
        }

        UUID resolvedCampusId =
                explicitCampusId != null
                        ? explicitCampusId
                        : (contextCampusId != null
                                ? contextCampusId
                                : (parentAnswer != null ? parentAnswer.getCampusId() : null));

        // Idempotency check BEFORE executing embedding / synthesis
        String requestDigest =
                computeCreateAnswerDigest(
                        question,
                        explicitCampusId,
                        contextType,
                        request.contextId(),
                        request.parentAnswerId(),
                        supplementFacts,
                        topK,
                        request.asOf());
        if (normalizedKey != null) {
            Optional<CommandReceiptRecord> existing =
                    commandReceiptService.findByActorOperationAndKey(
                            actor.accountId(), OP_CREATE_QA_ANSWER, normalizedKey);
            if (existing.isPresent()) {
                return handleAnswerReplay(actor, existing.get(), requestDigest);
            }
        }

        // Combine question with parent question for follow-ups after NEEDS_CLARIFICATION
        String effectiveQuestion =
                parentAnswer != null && parentAnswer.getQuestion() != null
                        ? parentAnswer.getQuestion() + "\n补充说明：" + question
                        : question;
        Map<String, String> effectiveFacts = mergeFacts(parentAnswer, supplementFacts);

        // Resolve campus scope or trigger missing-campus clarification
        CampusResolution campusResolution =
                resolveEffectiveCampusScope(actor, resolvedCampusId, effectiveQuestion, campusById);

        UUID answerId = UUID.randomUUID();
        QaAnswerDO answerRow;
        List<QaCitationDO> citationRows = new ArrayList<>();
        List<QaClaimVO> verifiedClaims = new ArrayList<>();

        if (campusResolution.needsCampusClarification()) {
            List<QaMissingFactVO> missing = new ArrayList<>();
            missing.add(
                    new QaMissingFactVO(
                            "campusId",
                            "发生校区",
                            "请明确事件或咨询涉及的具体校区（如东校区或西校区），以便仅检索该校区现行有效条款。",
                            true));
            if (needsLocationFactAlongsideCampus(effectiveQuestion, effectiveFacts)) {
                missing.add(
                        new QaMissingFactVO(
                                "location",
                                "具体楼宇与楼层",
                                "请补充疑似烟味或险情所在的教学楼名称、楼层或具体位置。",
                                true));
            }
            String text = buildClarificationText(missing);
            int promptTokens = estimateTokens(effectiveQuestion);
            int completionTokens = estimateTokens(text);
            answerRow =
                    buildBaseAnswerDO(
                            answerId,
                            actor.accountId(),
                            request.parentAnswerId(),
                            contextType,
                            request.contextId(),
                            null,
                            List.of(),
                            question,
                            effectiveFacts,
                            retrievedAt,
                            QaAnswerStatus.NEEDS_CLARIFICATION,
                            text,
                            List.of(),
                            missing,
                            null,
                            List.of(),
                            properties.getQaModelName(),
                            properties.getQaPromptVersion(),
                            promptTokens,
                            completionTokens,
                            null,
                            null,
                            now);
        } else {
            List<UUID> effectiveCampusIds = campusResolution.effectiveCampusIds();
            UUID primaryCampusId = campusResolution.primaryCampusId();
            List<CampusSnapshot> scopeCampuses =
                    effectiveCampusIds.stream()
                            .map(campusById::get)
                            .filter(c -> c != null)
                            .toList();

            // 1. Retrieve strictly active, ready, non-withdrawn, valid-at-retrievedAt, in-scope chunks
            String retrievalText = buildRetrievalQuery(effectiveQuestion, effectiveFacts);
            float[] queryEmbedding = embeddingPort.embed(retrievalText);
            String vectorLiteral = VectorLiteralFormatter.format(queryEmbedding);
            List<KbSearchHitRow> searchRows =
                    effectiveCampusIds.isEmpty()
                            ? List.of()
                            : kbVectorStoreMapper.searchActiveClauses(
                                    vectorLiteral, effectiveCampusIds, null, retrievedAt, topK);

            List<RetrievedClauseCandidate> candidates =
                    searchRows.stream().map(QaAnswerService::toCandidate).toList();
            Map<UUID, RetrievedClauseCandidate> candidateByChunkId =
                    candidates.stream()
                            .collect(
                                    Collectors.toMap(
                                            RetrievedClauseCandidate::chunkId,
                                            Function.identity(),
                                            (a, b) -> a,
                                            LinkedHashMap::new));
            Map<UUID, RetrievedClauseCandidate> candidateByClauseVersionId =
                    candidates.stream()
                            .collect(
                                    Collectors.toMap(
                                            RetrievedClauseCandidate::clauseVersionId,
                                            Function.identity(),
                                            (a, b) -> a,
                                            LinkedHashMap::new));

            // 2. Synthesize grounded answer (catch generation failure to persist FAILED state)
            try {
                QaSynthesisOutput rawOutput =
                        synthesisPort.synthesize(
                                new QaSynthesisInput(
                                        effectiveQuestion,
                                        effectiveFacts,
                                        candidates,
                                        scopeCampuses,
                                        primaryCampusId != null));

                VerifiedSynthesis verified =
                        verifyAndGroundOutput(
                                answerId,
                                rawOutput,
                                candidateByChunkId,
                                candidateByClauseVersionId,
                                scopeCampuses,
                                now);
                verifiedClaims.addAll(verified.claims());
                citationRows.addAll(verified.citations());

                answerRow =
                        buildBaseAnswerDO(
                                answerId,
                                actor.accountId(),
                                request.parentAnswerId(),
                                contextType,
                                request.contextId(),
                                primaryCampusId,
                                effectiveCampusIds,
                                question,
                                effectiveFacts,
                                retrievedAt,
                                verified.status(),
                                verified.answerText(),
                                verifiedClaims,
                                verified.missingFacts(),
                                verified.conflictSummary(),
                                verified.conflictGroups(),
                                rawOutput.modelName(),
                                rawOutput.promptVersion(),
                                Math.max(0, rawOutput.promptTokens()),
                                Math.max(0, rawOutput.completionTokens()),
                                null,
                                null,
                                now);
            } catch (QaGenerationException ex) {
                String errCode =
                        ex.getErrorCode() == null || ex.getErrorCode().isBlank()
                                ? ErrorCode.LLM_PROVIDER_ERROR
                                : ex.getErrorCode();
                String errMsg =
                        ex.getMessage() == null || ex.getMessage().isBlank()
                                ? "模型生成调用失败"
                                : ex.getMessage();
                answerRow =
                        buildBaseAnswerDO(
                                answerId,
                                actor.accountId(),
                                request.parentAnswerId(),
                                contextType,
                                request.contextId(),
                                primaryCampusId,
                                effectiveCampusIds,
                                question,
                                effectiveFacts,
                                retrievedAt,
                                QaAnswerStatus.FAILED,
                                "",
                                List.of(),
                                List.of(),
                                null,
                                List.of(),
                                properties.getQaModelName(),
                                properties.getQaPromptVersion(),
                                estimateTokens(retrievalText),
                                0,
                                errCode,
                                errMsg,
                                now);
                auditTrailService.recordAttempt(
                        traceId,
                        actor.accountId(),
                        primaryCampusId,
                        OP_CREATE_QA_ANSWER,
                        answerId,
                        null,
                        "FAILED",
                        errCode);
            }
        }

        try {
            QaAnswerDO finalAnswerRow = answerRow;
            transactionTemplate.executeWithoutResult(
                    status -> {
                        qaAnswerMapper.insertAnswer(finalAnswerRow);
                        for (QaCitationDO citation : citationRows) {
                            qaAnswerMapper.insertCitation(citation);
                        }
                        if (normalizedKey != null) {
                            commandReceiptService.recordReceipt(
                                    actor.accountId(),
                                    OP_CREATE_QA_ANSWER,
                                    normalizedKey,
                                    requestDigest,
                                    null,
                                    finalAnswerRow.getId(),
                                    writeJson(
                                            Map.of(
                                                    "answerId", finalAnswerRow.getId().toString(),
                                                    "status", finalAnswerRow.getStatus())),
                                    now);
                        }
                        if (!QaAnswerStatus.FAILED.name().equals(finalAnswerRow.getStatus())) {
                            auditTrailService.recordFact(
                                    "KNOWLEDGE",
                                    finalAnswerRow.getId(),
                                    1L,
                                    1,
                                    "QA_ANSWER_CREATED",
                                    finalAnswerRow.getCampusId(),
                                    actor.accountId(),
                                    now,
                                    null,
                                    finalAnswerRow.getStatus(),
                                    contextType == QaContextType.INCIDENT
                                            ? request.contextId()
                                            : null,
                                    null,
                                    null,
                                    "ADMIN",
                                    writeJson(
                                            Map.of(
                                                    "status", finalAnswerRow.getStatus(),
                                                    "citationCount", citationRows.size())));
                        }
                    });
        } catch (DataIntegrityViolationException ex) {
            if (normalizedKey != null) {
                Optional<CommandReceiptRecord> concurrent =
                        commandReceiptService.findByActorOperationAndKey(
                                actor.accountId(), OP_CREATE_QA_ANSWER, normalizedKey);
                if (concurrent.isPresent()) {
                    return handleAnswerReplay(actor, concurrent.get(), requestDigest);
                }
            }
            throw ex;
        }

        return new CreateQaAnswerResult(loadAnswerResponse(answerRow.getId()), false);
    }

    public QaAnswerResponse getAnswer(AuthenticatedActor actor, UUID answerId) {
        if (actor == null) {
            throw BizException.unauthenticated("未检测到有效登录会话");
        }
        QaAnswerDO answer = qaAnswerMapper.selectAnswerById(answerId);
        if (answer == null || !canViewAnswer(actor, answer)) {
            throw BizException.notFound("问答记录不存在或无权查看");
        }
        return assembleAnswerResponse(answer);
    }

    public CreateQaResolutionResult createResolution(
            AuthenticatedActor actor,
            UUID answerId,
            CreateQaResolutionRequest request,
            String idempotencyKey,
            String traceId) {
        if (actor == null) {
            throw BizException.unauthenticated("未检测到有效登录会话");
        }
        if (!actor.isDutyAdmin()) {
            auditTrailService.recordAttempt(
                    traceId,
                    actor.accountId(),
                    actor.homeCampusId(),
                    OP_CREATE_QA_RESOLUTION,
                    answerId,
                    null,
                    "REJECTED",
                    ErrorCode.FORBIDDEN);
            throw BizException.forbidden("仅值班管理员可登记冲突条款的人工采信理由");
        }

        QaAnswerDO answer = qaAnswerMapper.selectAnswerById(answerId);
        if (answer == null || !canViewAnswer(actor, answer)) {
            throw BizException.notFound("问答记录不存在或无权查看");
        }

        // Verify campus authorization on the answer's scope
        if (answer.getCampusId() != null && !actor.hasCampusGrant(answer.getCampusId())) {
            throw BizException.forbidden("当前管理员未获该回答所属校区的管理授权");
        }

        List<UUID> adoptedIds =
                request.adoptedClauseVersionIds() == null
                        ? List.of()
                        : new ArrayList<>(new LinkedHashSet<>(request.adoptedClauseVersionIds()));
        String reason = request.reason() == null ? "" : request.reason().trim();
        if (adoptedIds.isEmpty()) {
            throw BizException.validationError("请至少选择一条已引用的条款版本作为采信依据");
        }
        if (reason.isEmpty() || reason.length() > 1000) {
            throw BizException.validationError("采信理由不能为空且不能超过 1000 字符");
        }

        String normalizedKey = normalizeIdempotencyKey(idempotencyKey);
        String requestDigest = computeResolutionDigest(answerId, adoptedIds, reason);
        if (normalizedKey != null) {
            Optional<CommandReceiptRecord> existing =
                    commandReceiptService.findByActorOperationAndKey(
                            actor.accountId(), OP_CREATE_QA_RESOLUTION, normalizedKey);
            if (existing.isPresent()) {
                return handleResolutionReplay(existing.get(), requestDigest);
            }
        }

        if (!QaAnswerStatus.CONFLICT.name().equals(answer.getStatus())) {
            throw BizException.conflict(
                    ErrorCode.QA_RESOLUTION_NOT_APPLICABLE,
                    "仅状态为 CONFLICT 的问答记录支持登记冲突采信理由");
        }

        List<QaCitationViewRow> citations = qaAnswerMapper.selectCitationsByAnswerId(answerId);
        Set<UUID> citedClauseVersionIds =
                citations.stream()
                        .map(QaCitationViewRow::getClauseVersionId)
                        .collect(Collectors.toSet());
        for (UUID adoptedId : adoptedIds) {
            if (!citedClauseVersionIds.contains(adoptedId)) {
                throw BizException.validationError(
                        "采信的条款版本 " + adoptedId + " 不属于本次冲突回答的已引用来源集合");
            }
        }

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        UUID resolutionId = UUID.randomUUID();
        QaResolutionDO resolutionDO = new QaResolutionDO();
        resolutionDO.setId(resolutionId);
        resolutionDO.setAnswerId(answerId);
        resolutionDO.setAdminId(actor.accountId());
        resolutionDO.setReason(reason);
        resolutionDO.setCitedClauseVersionIds(
                writeJson(adoptedIds.stream().map(UUID::toString).toList()));
        resolutionDO.setDecidedAt(now);

        int existingCount = qaAnswerMapper.selectResolutionsByAnswerId(answerId).size();

        try {
            transactionTemplate.executeWithoutResult(
                    status -> {
                        qaAnswerMapper.insertResolution(resolutionDO);
                        if (normalizedKey != null) {
                            commandReceiptService.recordReceipt(
                                    actor.accountId(),
                                    OP_CREATE_QA_RESOLUTION,
                                    normalizedKey,
                                    requestDigest,
                                    null,
                                    resolutionId,
                                    writeJson(
                                            Map.of(
                                                    "resolutionId", resolutionId.toString(),
                                                    "answerId", answerId.toString())),
                                    now);
                        }
                        auditTrailService.recordFact(
                                "KNOWLEDGE",
                                answerId,
                                existingCount + 2L,
                                1,
                                "QA_CONFLICT_RESOLVED",
                                answer.getCampusId(),
                                actor.accountId(),
                                now,
                                QaAnswerStatus.CONFLICT.name(),
                                QaAnswerStatus.CONFLICT.name(),
                                QaContextType.INCIDENT.name().equals(answer.getContextType())
                                        ? answer.getContextId()
                                        : null,
                                null,
                                null,
                                "ADMIN",
                                writeJson(
                                        Map.of(
                                                "resolutionId", resolutionId.toString(),
                                                "adoptedClauseVersionIds",
                                                        adoptedIds.stream()
                                                                .map(UUID::toString)
                                                                .toList(),
                                                "reason", reason)));
                    });
        } catch (DataIntegrityViolationException ex) {
            if (normalizedKey != null) {
                Optional<CommandReceiptRecord> concurrent =
                        commandReceiptService.findByActorOperationAndKey(
                                actor.accountId(), OP_CREATE_QA_RESOLUTION, normalizedKey);
                if (concurrent.isPresent()) {
                    return handleResolutionReplay(concurrent.get(), requestDigest);
                }
            }
            throw ex;
        }

        QaResolutionViewRow saved = qaAnswerMapper.selectResolutionById(resolutionId);
        QaResolutionVO vo =
                saved != null
                        ? toResolutionVO(saved)
                        : new QaResolutionVO(
                                resolutionId,
                                answerId,
                                actor.accountId(),
                                actor.displayName(),
                                adoptedIds,
                                reason,
                                now);
        return new CreateQaResolutionResult(vo, false);
    }

    public int sseChunkChars() {
        return Math.max(4, properties.getQaSseChunkChars());
    }

    private CreateQaAnswerResult handleAnswerReplay(
            AuthenticatedActor actor, CommandReceiptRecord receipt, String requestDigest) {
        if (!receipt.requestDigest().equals(requestDigest)) {
            throw BizException.conflict(
                    ErrorCode.IDEMPOTENCY_CONFLICT,
                    "同一 Idempotency-Key 已被用于不同内容的问答请求");
        }
        QaAnswerDO existingAnswer = qaAnswerMapper.selectAnswerById(receipt.resultRef());
        if (existingAnswer == null || !canViewAnswer(actor, existingAnswer)) {
            throw BizException.notFound("原问答记录不可访问");
        }
        return new CreateQaAnswerResult(assembleAnswerResponse(existingAnswer), true);
    }

    private CreateQaResolutionResult handleResolutionReplay(
            CommandReceiptRecord receipt, String requestDigest) {
        if (!receipt.requestDigest().equals(requestDigest)) {
            throw BizException.conflict(
                    ErrorCode.IDEMPOTENCY_CONFLICT,
                    "同一 Idempotency-Key 已被用于不同内容的冲突采信请求");
        }
        QaResolutionViewRow existing = qaAnswerMapper.selectResolutionById(receipt.resultRef());
        if (existing == null) {
            throw BizException.notFound("原冲突采信记录不存在");
        }
        return new CreateQaResolutionResult(toResolutionVO(existing), true);
    }

    private boolean canViewAnswer(AuthenticatedActor actor, QaAnswerDO answer) {
        if (answer == null || actor == null) {
            return false;
        }
        if (actor.accountId().equals(answer.getAskerId())) {
            return true;
        }
        if (!actor.isDutyAdmin()) {
            return false;
        }
        if (QaContextType.INCIDENT.name().equals(answer.getContextType())
                && answer.getContextId() != null) {
            return contextLookupPort
                    .findIncident(answer.getContextId())
                    .map(incident -> actor.hasCampusGrant(incident.campusId()))
                    .orElse(false);
        }
        if (QaContextType.REPORT.name().equals(answer.getContextType())
                && answer.getContextId() != null) {
            return contextLookupPort
                    .findReport(answer.getContextId())
                    .map(report -> actor.hasCampusGrant(report.occurredCampusId()))
                    .orElse(false);
        }
        return false;
    }

    private UUID resolveAndValidateContextCampus(
            AuthenticatedActor actor, QaContextType contextType, UUID contextId) {
        if (contextType == QaContextType.GENERAL) {
            return null;
        }
        if (contextType == QaContextType.INCIDENT) {
            if (!actor.isDutyAdmin()) {
                throw BizException.forbidden("仅值班管理员可在事件上下文中发起问答");
            }
            IncidentContextSnapshot incident =
                    contextLookupPort
                            .findIncident(contextId)
                            .orElseThrow(() -> BizException.notFound("关联事件不存在或无权访问"));
            if (!actor.hasCampusGrant(incident.campusId())) {
                throw BizException.notFound("关联事件不存在或无权访问");
            }
            return incident.campusId();
        }
        // REPORT context
        ReportContextSnapshot report =
                contextLookupPort
                        .findReport(contextId)
                        .orElseThrow(() -> BizException.notFound("关联上报不存在或无权访问"));
        boolean isReporter = actor.accountId().equals(report.reporterId());
        boolean isAuthorizedAdmin =
                actor.isDutyAdmin() && actor.hasCampusGrant(report.occurredCampusId());
        if (!isReporter && !isAuthorizedAdmin) {
            throw BizException.notFound("关联上报不存在或无权访问");
        }
        return report.occurredCampusId();
    }

    private void validateExplicitCampusAccess(
            AuthenticatedActor actor, UUID campusId, Map<UUID, CampusSnapshot> campusById) {
        if (actor.isDutyAdmin()) {
            if (!actor.hasCampusGrant(campusId)) {
                throw BizException.forbidden("当前管理员未获该校区的管理授权");
            }
            return;
        }
        if (actor.isResponder()) {
            if (!campusId.equals(actor.homeCampusId())) {
                throw BizException.forbidden("处置人员仅可查询本人所属校区的适用条款");
            }
            return;
        }
        if (!campusById.containsKey(campusId)) {
            throw BizException.validationError("指定的校区不存在");
        }
    }

    private CampusResolution resolveEffectiveCampusScope(
            AuthenticatedActor actor,
            UUID resolvedCampusId,
            String effectiveQuestion,
            Map<UUID, CampusSnapshot> campusById) {
        if (resolvedCampusId != null) {
            return new CampusResolution(false, resolvedCampusId, List.of(resolvedCampusId));
        }

        // Determine candidate campuses accessible to this actor
        List<CampusSnapshot> accessibleCampuses;
        if (actor.isResponder()) {
            CampusSnapshot home = campusById.get(actor.homeCampusId());
            return new CampusResolution(
                    false,
                    actor.homeCampusId(),
                    home == null ? List.of(actor.homeCampusId()) : List.of(home.id()));
        } else if (actor.isDutyAdmin()) {
            accessibleCampuses =
                    actor.authorizedCampusIds().stream()
                            .sorted()
                            .map(campusById::get)
                            .filter(c -> c != null)
                            .toList();
            if (accessibleCampuses.size() == 1) {
                UUID onlyId = accessibleCampuses.get(0).id();
                return new CampusResolution(false, onlyId, List.of(onlyId));
            }
        } else {
            accessibleCampuses =
                    campusById.values().stream()
                            .sorted(Comparator.comparing(CampusSnapshot::code))
                            .toList();
            if (accessibleCampuses.size() == 1) {
                UUID onlyId = accessibleCampuses.get(0).id();
                return new CampusResolution(false, onlyId, List.of(onlyId));
            }
        }

        // Check if the question explicitly says campus is unknown
        boolean explicitlyUnknownCampus =
                UNKNOWN_CAMPUS_MARKERS.stream().anyMatch(effectiveQuestion::contains);
        if (explicitlyUnknownCampus) {
            return new CampusResolution(true, null, List.of());
        }

        // Try to infer a unique accessible campus name mentioned in the question
        List<CampusSnapshot> mentioned =
                accessibleCampuses.stream()
                        .filter(
                                c ->
                                        effectiveQuestion.contains(c.name())
                                                || effectiveQuestion
                                                        .toUpperCase(Locale.ROOT)
                                                        .contains(c.code().toUpperCase(Locale.ROOT)))
                        .toList();
        if (mentioned.size() == 1) {
            UUID matchedId = mentioned.get(0).id();
            return new CampusResolution(false, matchedId, List.of(matchedId));
        }

        // Multiple candidate campuses and no campus specified -> ask ONLY for necessary campus fact
        return new CampusResolution(true, null, List.of());
    }

    private static boolean needsLocationFactAlongsideCampus(
            String question, Map<String, String> facts) {
        if (facts.containsKey("location") || facts.containsKey("building")) {
            return false;
        }
        return UNKNOWN_LOCATION_MARKERS.stream().anyMatch(question::contains);
    }

    private VerifiedSynthesis verifyAndGroundOutput(
            UUID answerId,
            QaSynthesisOutput raw,
            Map<UUID, RetrievedClauseCandidate> candidateByChunkId,
            Map<UUID, RetrievedClauseCandidate> candidateByClauseVersionId,
            List<CampusSnapshot> scopeCampuses,
            Instant now) {
        QaAnswerStatus status = raw.status() == null ? QaAnswerStatus.INSUFFICIENT_EVIDENCE : raw.status();
        if (status == QaAnswerStatus.NEEDS_CLARIFICATION) {
            List<QaMissingFactVO> missing =
                    raw.missingFacts() == null || raw.missingFacts().isEmpty()
                            ? List.of(
                                    new QaMissingFactVO(
                                            "location",
                                            "关键现场事实",
                                            "请补充影响判断的地点、楼层或现场情况。",
                                            true))
                            : raw.missingFacts();
            String text =
                    raw.answerText() == null || raw.answerText().isBlank()
                            ? buildClarificationText(missing)
                            : raw.answerText().trim();
            return new VerifiedSynthesis(status, text, List.of(), List.of(), missing, null, List.of());
        }

        List<QaClaimVO> verifiedClaims = new ArrayList<>();
        List<QaCitationDO> verifiedCitations = new ArrayList<>();
        Set<String> dedupClaimChunk = new LinkedHashSet<>();

        List<SynthesizedClaim> rawClaims = raw.claims() == null ? List.of() : raw.claims();
        int nextClaimNo = 1;
        for (SynthesizedClaim rawClaim : rawClaims) {
            if (rawClaim.statement() == null || rawClaim.statement().isBlank()) {
                continue;
            }
            int claimNo = rawClaim.claimNo() >= 1 ? rawClaim.claimNo() : nextClaimNo;
            nextClaimNo = Math.max(nextClaimNo + 1, claimNo + 1);

            List<UUID> claimCitationIds = new ArrayList<>();
            List<SynthesizedCitation> rawCits =
                    rawClaim.citations() == null ? List.of() : rawClaim.citations();
            for (SynthesizedCitation rawCit : rawCits) {
                RetrievedClauseCandidate candidate =
                        resolveVerifiedCandidate(
                                rawCit, candidateByChunkId, candidateByClauseVersionId);
                if (candidate == null) {
                    continue;
                }
                String dedupKey = claimNo + ":" + candidate.chunkId();
                if (!dedupClaimChunk.add(dedupKey)) {
                    continue;
                }
                UUID citationId = UUID.randomUUID();
                int start = Math.max(0, candidate.startOffset());
                int end = Math.max(start + 1, candidate.endOffset());
                String quotedText =
                        rawCit.quotedText() != null && !rawCit.quotedText().isBlank()
                                ? rawCit.quotedText().trim()
                                : candidate.chunkContent();
                if (quotedText.length() > 1000) {
                    quotedText = quotedText.substring(0, 1000);
                }

                QaCitationDO citDO = new QaCitationDO();
                citDO.setId(citationId);
                citDO.setAnswerId(answerId);
                citDO.setClaimNo(claimNo);
                citDO.setChunkId(candidate.chunkId());
                citDO.setClauseVersionId(candidate.clauseVersionId());
                citDO.setQuotedRange(start + ".." + end);
                citDO.setStartOffset(start);
                citDO.setEndOffset(end);
                citDO.setQuotedText(quotedText);
                citDO.setRelevanceScore(candidate.score());
                citDO.setConflictSide(rawCit.conflictSide());
                citDO.setCreatedAt(now);

                verifiedCitations.add(citDO);
                claimCitationIds.add(citationId);
            }

            boolean supported = !claimCitationIds.isEmpty() && rawClaim.supported();
            String evidenceStatus =
                    status == QaAnswerStatus.CONFLICT && !claimCitationIds.isEmpty()
                            ? "CONFLICTING"
                            : (supported ? "SUPPORTED" : "UNSUPPORTED");
            verifiedClaims.add(
                    new QaClaimVO(
                            claimNo,
                            rawClaim.statement().trim(),
                            supported,
                            evidenceStatus,
                            claimCitationIds));
        }

        // Enforce strict grounding invariants
        if (status == QaAnswerStatus.ANSWERED && verifiedCitations.isEmpty()) {
            String fallbackText =
                    "在"
                            + describeScope(scopeCampuses)
                            + "现行有效条款中未核验到可直接支持该结论的引用出处，系统已降级为证据不足提示，不编造处置建议。";
            return new VerifiedSynthesis(
                    QaAnswerStatus.INSUFFICIENT_EVIDENCE,
                    fallbackText,
                    List.of(),
                    List.of(),
                    List.of(),
                    null,
                    List.of());
        }

        if (status == QaAnswerStatus.CONFLICT) {
            long distinctClauses =
                    verifiedCitations.stream()
                            .map(QaCitationDO::getClauseVersionId)
                            .distinct()
                            .count();
            if (distinctClauses < 2) {
                status =
                        distinctClauses == 1
                                ? QaAnswerStatus.ANSWERED
                                : QaAnswerStatus.INSUFFICIENT_EVIDENCE;
            }
        }

        if (status == QaAnswerStatus.INSUFFICIENT_EVIDENCE) {
            String text =
                    raw.answerText() == null || raw.answerText().isBlank()
                            ? "在当前有效范围与效期内未检索到适用条款，系统不编造处置结论，请联系值班管理员核实。"
                            : raw.answerText().trim();
            return new VerifiedSynthesis(
                    QaAnswerStatus.INSUFFICIENT_EVIDENCE,
                    text,
                    List.of(),
                    List.of(),
                    List.of(),
                    null,
                    List.of());
        }

        List<QaConflictGroupVO> verifiedGroups = new ArrayList<>();
        if (status == QaAnswerStatus.CONFLICT && raw.conflictGroups() != null) {
            Set<UUID> validClauseIds =
                    verifiedCitations.stream()
                            .map(QaCitationDO::getClauseVersionId)
                            .collect(Collectors.toSet());
            for (QaConflictGroupVO g : raw.conflictGroups()) {
                List<UUID> filteredIds =
                        g.clauseVersionIds() == null
                                ? List.of()
                                : g.clauseVersionIds().stream()
                                        .filter(validClauseIds::contains)
                                        .distinct()
                                        .toList();
                if (filteredIds.size() >= 2) {
                    verifiedGroups.add(
                            new QaConflictGroupVO(
                                    g.topic(), g.sideALabel(), g.sideBLabel(), filteredIds));
                }
            }
        }

        String text =
                raw.answerText() == null || raw.answerText().isBlank()
                        ? verifiedClaims.stream()
                                .map(c -> c.claimNo() + ". " + c.statement())
                                .collect(Collectors.joining("\n"))
                        : raw.answerText().trim();

        return new VerifiedSynthesis(
                status,
                text,
                verifiedClaims,
                verifiedCitations,
                List.of(),
                status == QaAnswerStatus.CONFLICT ? raw.conflictSummary() : null,
                verifiedGroups);
    }

    private static RetrievedClauseCandidate resolveVerifiedCandidate(
            SynthesizedCitation cit,
            Map<UUID, RetrievedClauseCandidate> byChunkId,
            Map<UUID, RetrievedClauseCandidate> byClauseVersionId) {
        if (cit.chunkId() != null) {
            RetrievedClauseCandidate exact = byChunkId.get(cit.chunkId());
            if (exact != null
                    && (cit.clauseVersionId() == null
                            || exact.clauseVersionId().equals(cit.clauseVersionId()))) {
                return exact;
            }
        }
        if (cit.clauseVersionId() != null) {
            return byClauseVersionId.get(cit.clauseVersionId());
        }
        return null;
    }

    private QaAnswerResponse loadAnswerResponse(UUID answerId) {
        QaAnswerDO row = qaAnswerMapper.selectAnswerById(answerId);
        if (row == null) {
            throw BizException.notFound("问答记录不存在");
        }
        return assembleAnswerResponse(row);
    }

    private QaAnswerResponse assembleAnswerResponse(QaAnswerDO row) {
        List<QaCitationVO> citations =
                qaAnswerMapper.selectCitationsByAnswerId(row.getId()).stream()
                        .map(QaAnswerService::toCitationVO)
                        .toList();
        List<QaResolutionVO> resolutions =
                qaAnswerMapper.selectResolutionsByAnswerId(row.getId()).stream()
                        .map(this::toResolutionVO)
                        .toList();

        List<UUID> effectiveCampusIds = parseUuidListJson(row.getEffectiveCampusIds());
        Map<String, String> supplementFacts = parseStringMapJson(row.getSupplementFacts());
        List<QaClaimVO> claims = parseJsonList(row.getClaims(), new TypeReference<>() {});
        List<QaMissingFactVO> missingFacts =
                parseJsonList(row.getMissingFacts(), new TypeReference<>() {});
        List<QaConflictGroupVO> conflictGroups =
                parseJsonList(row.getConflictGroups(), new TypeReference<>() {});

        return new QaAnswerResponse(
                row.getId(),
                row.getAskerId(),
                row.getParentAnswerId(),
                row.getContextType(),
                row.getContextId(),
                row.getCampusId(),
                effectiveCampusIds,
                row.getQuestion(),
                supplementFacts,
                row.getRetrievedAt(),
                row.getStatus(),
                row.getAnswerText() == null ? "" : row.getAnswerText(),
                claims,
                citations,
                missingFacts,
                row.getConflictSummary(),
                conflictGroups,
                resolutions,
                row.getModelName(),
                row.getPromptVersion(),
                new QaUsageVO(
                        row.getPromptTokens() == null ? 0 : row.getPromptTokens(),
                        row.getCompletionTokens() == null ? 0 : row.getCompletionTokens()),
                row.getErrorCode(),
                row.getErrorMessage(),
                row.getCreatedAt());
    }

    private QaAnswerDO buildBaseAnswerDO(
            UUID id,
            UUID askerId,
            UUID parentAnswerId,
            QaContextType contextType,
            UUID contextId,
            UUID campusId,
            List<UUID> effectiveCampusIds,
            String question,
            Map<String, String> supplementFacts,
            Instant retrievedAt,
            QaAnswerStatus status,
            String answerText,
            List<QaClaimVO> claims,
            List<QaMissingFactVO> missingFacts,
            String conflictSummary,
            List<QaConflictGroupVO> conflictGroups,
            String modelName,
            String promptVersion,
            int promptTokens,
            int completionTokens,
            String errorCode,
            String errorMessage,
            Instant createdAt) {
        QaAnswerDO row = new QaAnswerDO();
        row.setId(id);
        row.setAskerId(askerId);
        row.setParentAnswerId(parentAnswerId);
        row.setContextType(contextType.name());
        row.setContextId(contextId);
        row.setCampusId(campusId);
        row.setEffectiveCampusIds(
                writeJson(effectiveCampusIds.stream().map(UUID::toString).toList()));
        row.setQuestion(question);
        row.setSupplementFacts(writeJson(supplementFacts));
        row.setRetrievedAt(retrievedAt);
        row.setStatus(status.name());
        row.setAnswerText(answerText == null ? "" : answerText);
        row.setClaims(writeJson(claims));
        row.setMissingFacts(writeJson(missingFacts));
        row.setConflictSummary(conflictSummary);
        row.setConflictGroups(writeJson(conflictGroups));
        row.setModelName(modelName == null ? properties.getQaModelName() : modelName);
        row.setPromptVersion(
                promptVersion == null ? properties.getQaPromptVersion() : promptVersion);
        row.setPromptTokens(promptTokens);
        row.setCompletionTokens(completionTokens);
        row.setErrorCode(errorCode);
        row.setErrorMessage(errorMessage);
        row.setCreatedAt(createdAt);
        return row;
    }

    private static RetrievedClauseCandidate toCandidate(KbSearchHitRow row) {
        double roundedScore =
                Math.round((row.getScore() == null ? 0.0 : row.getScore()) * 10000.0) / 10000.0;
        return new RetrievedClauseCandidate(
                row.getChunkId(),
                row.getClauseVersionId(),
                row.getClauseId(),
                row.getClauseKey(),
                row.getVersionId(),
                row.getEdition(),
                row.getSourceId(),
                row.getSourceCode(),
                row.getSourceTitle(),
                row.getPublisher(),
                row.getLocator(),
                row.getClauseTitle(),
                row.getChunkContent(),
                row.getStartOffset() == null ? 0 : row.getStartOffset(),
                row.getEndOffset() == null ? Math.max(1, row.getChunkContent().length()) : row.getEndOffset(),
                roundedScore);
    }

    private static QaCitationVO toCitationVO(QaCitationViewRow row) {
        double roundedScore =
                Math.round((row.getRelevanceScore() == null ? 0.0 : row.getRelevanceScore()) * 10000.0)
                        / 10000.0;
        return new QaCitationVO(
                row.getCitationId(),
                row.getClaimNo() == null ? 1 : row.getClaimNo(),
                row.getChunkId(),
                row.getClauseVersionId(),
                row.getClauseId(),
                row.getClauseKey(),
                row.getVersionId(),
                row.getEdition(),
                row.getSourceId(),
                row.getSourceCode(),
                row.getSourceTitle(),
                row.getPublisher(),
                row.getLocator(),
                row.getClauseTitle(),
                row.getQuotedRange(),
                row.getStartOffset() == null ? 0 : row.getStartOffset(),
                row.getEndOffset() == null ? 1 : row.getEndOffset(),
                row.getQuotedText(),
                roundedScore,
                row.getConflictSide());
    }

    private QaResolutionVO toResolutionVO(QaResolutionViewRow row) {
        return new QaResolutionVO(
                row.getId(),
                row.getAnswerId(),
                row.getAdminId(),
                row.getAdminDisplayName(),
                parseUuidListJson(row.getCitedClauseVersionIds()),
                row.getReason(),
                row.getDecidedAt());
    }

    private static QaContextType parseContextType(String raw) {
        if (raw == null || raw.isBlank()) {
            return QaContextType.GENERAL;
        }
        try {
            return QaContextType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw BizException.validationError("contextType 仅支持 GENERAL、INCIDENT 或 REPORT");
        }
    }

    private static String normalizeIdempotencyKey(String key) {
        if (key == null) {
            return null;
        }
        String trimmed = key.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > 128) {
            throw BizException.validationError("Idempotency-Key 长度不能超过 128 字符");
        }
        return trimmed;
    }

    private static Map<String, String> sanitizeSupplementFacts(Map<String, String> input) {
        if (input == null || input.isEmpty()) {
            return Map.of();
        }
        if (input.size() > 20) {
            throw BizException.validationError("supplementFacts 最多包含 20 项");
        }
        Map<String, String> clean = new TreeMap<>();
        for (Map.Entry<String, String> entry : input.entrySet()) {
            String k = entry.getKey() == null ? "" : entry.getKey().trim();
            String v = entry.getValue() == null ? "" : entry.getValue().trim();
            if (k.isEmpty() || k.length() > 64) {
                throw BizException.validationError("supplementFacts 键长度须为 1–64 字符");
            }
            if (v.length() > 500) {
                throw BizException.validationError("supplementFacts 单项值长度不能超过 500 字符");
            }
            if (!v.isEmpty()) {
                clean.put(k, v);
            }
        }
        return clean;
    }

    private Map<String, String> mergeFacts(QaAnswerDO parent, Map<String, String> current) {
        Map<String, String> merged = new LinkedHashMap<>();
        if (parent != null) {
            merged.putAll(parseStringMapJson(parent.getSupplementFacts()));
        }
        merged.putAll(current);
        return merged;
    }

    private static String buildRetrievalQuery(String question, Map<String, String> facts) {
        if (facts.isEmpty()) {
            return question;
        }
        StringBuilder sb = new StringBuilder(question);
        for (String v : facts.values()) {
            if (v != null && !v.isBlank()) {
                sb.append(' ').append(v.trim());
            }
        }
        return sb.toString();
    }

    private static String buildClarificationText(List<QaMissingFactVO> missingFacts) {
        StringBuilder sb = new StringBuilder("当前缺少判断适用预案所需的必要事实，请先补充后再为您定位现行有效条款：");
        for (QaMissingFactVO mf : missingFacts) {
            sb.append("\n- ").append(mf.label()).append("：").append(mf.prompt());
        }
        return sb.toString();
    }

    private static String describeScope(List<CampusSnapshot> campuses) {
        if (campuses == null || campuses.isEmpty()) {
            return "当前范围";
        }
        return campuses.stream().map(CampusSnapshot::name).collect(Collectors.joining("、"));
    }

    private String computeCreateAnswerDigest(
            String question,
            UUID campusId,
            QaContextType contextType,
            UUID contextId,
            UUID parentAnswerId,
            Map<String, String> supplementFacts,
            int topK,
            Instant asOf) {
        Map<String, Object> canonical = new LinkedHashMap<>();
        canonical.put("question", question);
        canonical.put("campusId", campusId == null ? null : campusId.toString());
        canonical.put("contextType", contextType.name());
        canonical.put("contextId", contextId == null ? null : contextId.toString());
        canonical.put("parentAnswerId", parentAnswerId == null ? null : parentAnswerId.toString());
        canonical.put("supplementFacts", new TreeMap<>(supplementFacts));
        canonical.put("topK", topK);
        canonical.put(
                "asOf",
                asOf == null ? null : asOf.truncatedTo(ChronoUnit.MICROS).toString());
        return TokenDigester.sha256Hex(writeJson(canonical));
    }

    private String computeResolutionDigest(
            UUID answerId, List<UUID> adoptedIds, String reason) {
        Map<String, Object> canonical = new LinkedHashMap<>();
        canonical.put("answerId", answerId.toString());
        canonical.put(
                "adoptedClauseVersionIds",
                adoptedIds.stream().map(UUID::toString).sorted().toList());
        canonical.put("reason", reason);
        return TokenDigester.sha256Hex(writeJson(canonical));
    }

    private Map<UUID, CampusSnapshot> loadAllCampusMap() {
        return campusDirectoryService.listAllCampusSnapshots().stream()
                .collect(Collectors.toMap(CampusSnapshot::id, Function.identity()));
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize QA JSON payload", ex);
        }
    }

    private List<UUID> parseUuidListJson(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<String> raw = objectMapper.readValue(json, new TypeReference<>() {});
            return raw.stream().map(UUID::fromString).toList();
        } catch (Exception ex) {
            return List.of();
        }
    }

    private Map<String, String> parseStringMapJson(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ex) {
            return Map.of();
        }
    }

    private <T> List<T> parseJsonList(String json, TypeReference<List<T>> typeRef) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, typeRef);
        } catch (Exception ex) {
            return List.of();
        }
    }

    private static int estimateTokens(String text) {
        if (text == null || text.isBlank()) {
            return 0;
        }
        return Math.max(1, (int) Math.ceil(text.length() / 1.8));
    }

    private record CampusResolution(
            boolean needsCampusClarification,
            UUID primaryCampusId,
            List<UUID> effectiveCampusIds) {}

    private record VerifiedSynthesis(
            QaAnswerStatus status,
            String answerText,
            List<QaClaimVO> claims,
            List<QaCitationDO> citations,
            List<QaMissingFactVO> missingFacts,
            String conflictSummary,
            List<QaConflictGroupVO> conflictGroups) {}
}
