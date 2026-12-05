package com.campuswatch.module.assistance.service;

import com.campuswatch.framework.common.error.BizException;
import com.campuswatch.framework.common.error.ErrorCode;
import com.campuswatch.framework.common.security.AuthenticatedActor;
import com.campuswatch.framework.common.security.TokenDigester;
import com.campuswatch.framework.web.json.JsonCodec;
import com.campuswatch.module.assistance.config.AssistantProperties;
import com.campuswatch.module.assistance.controller.vo.AssistantMissingFactVO;
import com.campuswatch.module.assistance.controller.vo.AssistantRunResponse;
import com.campuswatch.module.assistance.controller.vo.AssistantToolCallVO;
import com.campuswatch.module.assistance.controller.vo.AssistantUsageVO;
import com.campuswatch.module.assistance.controller.vo.AssistantVerifiedMaterialVO;
import com.campuswatch.module.assistance.controller.vo.CreateAssistantRunRequest;
import com.campuswatch.module.assistance.dal.AssistantRunMapper;
import com.campuswatch.module.assistance.dal.AssistantToolCallMapper;
import com.campuswatch.module.assistance.dal.dataobject.AssistantRunDO;
import com.campuswatch.module.assistance.dal.dataobject.AssistantToolCallDO;
import com.campuswatch.module.assistance.service.AssistantOrchestrationPort.SynthesisInput;
import com.campuswatch.module.assistance.service.AssistantOrchestrationPort.SynthesisOutput;
import com.campuswatch.module.confirmation.controller.vo.ActionDraftResponse;
import com.campuswatch.module.confirmation.controller.vo.DraftCitationInputVO;
import com.campuswatch.module.confirmation.service.ActionDraftService;
import com.campuswatch.module.confirmation.service.NoticeAudienceResolver;
import com.campuswatch.module.identity.controller.vo.CampusResponderListResponse;
import com.campuswatch.module.identity.controller.vo.CampusResponderVO;
import com.campuswatch.module.incident.controller.vo.IncidentDetailResponse;
import com.campuswatch.module.incident.controller.vo.IncidentLinkedReportVO;
import com.campuswatch.module.incident.controller.vo.ReportDetailResponse;
import com.campuswatch.module.knowledge.controller.vo.KnowledgeSearchHitVO;
import com.campuswatch.module.knowledge.controller.vo.KnowledgeSearchResponse;
import com.campuswatch.module.tracking.service.AuditTrailService;
import com.campuswatch.module.tracking.service.CommandReceiptRecord;
import com.campuswatch.module.tracking.service.CommandReceiptService;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Orchestrates read-only agent runs, tool-call logging, separate notice/task draft persistence,
 * timeout/failure preservation for manual takeover, and idempotent replay. Strictly delegates all
 * cross-domain reads and draft persistence through application services (never touches other
 * domains' DAL mappers or formal business tables).
 */
@Service
public class AssistantRunService {

    public static final String OP_CREATE_ASSISTANT_RUN = "CREATE_ASSISTANT_RUN";
    private static final String STEP_SYNTHESIZE = "synthesize_output";

    private final AssistantRunMapper assistantRunMapper;
    private final AssistantToolCallMapper assistantToolCallMapper;
    private final AssistantReadOnlyTools readOnlyTools;
    private final AssistantOrchestrationPort orchestrationPort;
    private final ActionDraftService actionDraftService;
    private final CommandReceiptService commandReceiptService;
    private final AuditTrailService auditTrailService;
    private final TransactionOperations transactionOperations;
    private final AssistantProperties properties;
    private final JsonCodec jsonCodec;
    private final Clock clock;

    public AssistantRunService(
            AssistantRunMapper assistantRunMapper,
            AssistantToolCallMapper assistantToolCallMapper,
            AssistantReadOnlyTools readOnlyTools,
            AssistantOrchestrationPort orchestrationPort,
            ActionDraftService actionDraftService,
            CommandReceiptService commandReceiptService,
            AuditTrailService auditTrailService,
            TransactionOperations transactionOperations,
            AssistantProperties properties,
            JsonCodec jsonCodec,
            Clock clock) {
        this.assistantRunMapper = assistantRunMapper;
        this.assistantToolCallMapper = assistantToolCallMapper;
        this.readOnlyTools = readOnlyTools;
        this.orchestrationPort = orchestrationPort;
        this.actionDraftService = actionDraftService;
        this.commandReceiptService = commandReceiptService;
        this.auditTrailService = auditTrailService;
        this.transactionOperations = transactionOperations;
        this.properties = properties;
        this.jsonCodec = jsonCodec;
        this.clock = clock;
    }

    public record CreateAssistantRunResult(AssistantRunResponse run, boolean replayed) {}

    public int sseChunkChars() {
        return Math.max(1, properties.getSseChunkChars());
    }

    public CreateAssistantRunResult createRun(
            AuthenticatedActor actor,
            CreateAssistantRunRequest request,
            String idempotencyKey,
            String traceId) {
        if (actor == null) {
            throw BizException.unauthenticated("未检测到有效登录会话");
        }
        AssistantContextType contextType = parseContextType(request.contextType());
        AssistantRunMode mode = parseMode(request.mode());
        validateRoleAndMode(actor, contextType, mode);

        String instruction =
                request.instruction() == null ? "" : request.instruction().trim();
        Map<String, String> supplementFacts = normalizeSupplementFacts(request.supplementFacts());
        String normalizedKey = normalizeOptionalKey(idempotencyKey);

        if (request.parentRunId() != null) {
            AssistantRunDO parent = assistantRunMapper.selectById(request.parentRunId());
            if (parent == null || !canViewRun(actor, parent)) {
                throw BizException.notFound("关联的前次运行 parentRunId 不存在或无权查看");
            }
            if (!parent.getContextType().equals(contextType.name())
                    || !parent.getContextId().equals(request.contextId())) {
                throw BizException.validationError("parentRunId 必须与本次运行属于同一事件或上报上下文");
            }
        }

        String requestDigest =
                computeRunRequestDigest(
                        contextType,
                        request.contextId(),
                        mode,
                        instruction,
                        request.parentRunId(),
                        supplementFacts);

        if (normalizedKey != null) {
            Optional<CommandReceiptRecord> existing =
                    commandReceiptService.findByActorOperationAndKey(
                            actor.accountId(), OP_CREATE_ASSISTANT_RUN, normalizedKey);
            if (existing.isPresent()) {
                CommandReceiptRecord receipt = existing.get();
                if (!requestDigest.equals(receipt.requestDigest())) {
                    auditTrailService.recordAttempt(
                            traceId,
                            actor.accountId(),
                            null,
                            OP_CREATE_ASSISTANT_RUN,
                            request.contextId(),
                            null,
                            "REJECTED",
                            ErrorCode.IDEMPOTENCY_CONFLICT);
                    throw BizException.conflict(
                            ErrorCode.IDEMPOTENCY_CONFLICT, "同一 Idempotency-Key 对应不同的智能体运行请求");
                }
                return new CreateAssistantRunResult(getRun(actor, receipt.resultRef()), true);
            }
        }

        Instant startedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
        UUID runId = UUID.randomUUID();
        List<AssistantToolCallDO> toolCallLogs = new ArrayList<>();
        List<AssistantVerifiedMaterialVO> verifiedMaterials = new ArrayList<>();

        IncidentDetailResponse incident = null;
        ReportDetailResponse report = null;
        UUID campusId;
        String searchQuery;

        // Step 1: Load authorized primary context via read-only tool (403/404 propagate as HTTP 4xx)
        if (contextType == AssistantContextType.INCIDENT) {
            Map<String, Object> args = Map.of("incidentId", request.contextId().toString());
            try {
                incident = readOnlyTools.getIncidentSummary(actor, request.contextId());
                campusId = incident.campusId();
                Map<String, Object> summary = new LinkedHashMap<>();
                summary.put("campusCode", incident.campusCode());
                summary.put("phase", incident.phase());
                summary.put("currentRisk", incident.currentRisk());
                summary.put("reportCount", incident.linkedReports().size());
                toolCallLogs.add(
                        succeededToolCall(
                                runId,
                                toolCallLogs.size() + 1,
                                AssistantReadOnlyTools.TOOL_GET_INCIDENT_SUMMARY,
                                args,
                                summary));
                String firstExcerpt =
                        incident.linkedReports().isEmpty()
                                ? incident.locationSummary()
                                : incident.linkedReports().get(0).description();
                verifiedMaterials.add(
                        new AssistantVerifiedMaterialVO(
                                "INCIDENT_SUMMARY",
                                incident.incidentId().toString(),
                                incident.campusName()
                                        + " · "
                                        + incident.locationSummary()
                                        + "（"
                                        + incident.linkedReports().size()
                                        + " 份上报，风险等级："
                                        + (incident.currentRisk() == null
                                                ? "待定级"
                                                : incident.currentRisk())
                                        + "）",
                                truncate(firstExcerpt, 240)));
                searchQuery = buildIncidentSearchQuery(incident, instruction);
            } catch (BizException ex) {
                throw ex;
            }
        } else {
            Map<String, Object> args = Map.of("reportId", request.contextId().toString());
            try {
                report = readOnlyTools.getReportSummary(actor, request.contextId());
                campusId = report.occurredCampusId();
                Map<String, Object> summary = new LinkedHashMap<>();
                summary.put("campusCode", report.occurredCampusCode());
                summary.put("reviewStatus", report.reviewStatus());
                summary.put("attachmentCount", report.attachments().size());
                summary.put("supplementCount", report.supplements().size());
                toolCallLogs.add(
                        succeededToolCall(
                                runId,
                                toolCallLogs.size() + 1,
                                AssistantReadOnlyTools.TOOL_GET_REPORT_SUMMARY,
                                args,
                                summary));
                verifiedMaterials.add(
                        new AssistantVerifiedMaterialVO(
                                "REPORT_SUMMARY",
                                report.reportId().toString(),
                                report.occurredCampusName() + " · " + report.location(),
                                truncate(report.description(), 240)));
                searchQuery = buildReportSearchQuery(report, instruction);
            } catch (BizException ex) {
                throw ex;
            }
        }

        // Step 2+: Execute remaining read-only tools & synthesis, capturing tool/model timeouts cleanly
        List<KnowledgeSearchHitVO> clauseHits = List.of();
        List<CampusResponderVO> eligibleResponders = List.of();

        try {
            if (mode != AssistantRunMode.REPORT_FOLLOW_UP) {
                Map<String, Object> searchArgs = new LinkedHashMap<>();
                searchArgs.put("campusId", campusId.toString());
                searchArgs.put("query", truncate(searchQuery, 120));
                searchArgs.put("topK", 4);
                try {
                    KnowledgeSearchResponse searchResp =
                            readOnlyTools.searchActiveClauses(actor, searchQuery, campusId, 4);
                    clauseHits = searchResp == null ? List.of() : searchResp.items();
                    toolCallLogs.add(
                            succeededToolCall(
                                    runId,
                                    toolCallLogs.size() + 1,
                                    AssistantReadOnlyTools.TOOL_SEARCH_ACTIVE_CLAUSES,
                                    searchArgs,
                                    Map.of("hitCount", clauseHits.size())));
                    for (KnowledgeSearchHitVO hit : clauseHits) {
                        verifiedMaterials.add(
                                new AssistantVerifiedMaterialVO(
                                        "KNOWLEDGE_CLAUSE",
                                        hit.clauseVersionId().toString(),
                                        "《" + hit.sourceTitle() + "》v" + hit.edition() + " · " + hit.locator(),
                                        truncate(hit.snippet(), 200)));
                    }
                } catch (AssistantExecutionException ex) {
                    toolCallLogs.add(
                            failedToolCall(
                                    runId,
                                    toolCallLogs.size() + 1,
                                    AssistantReadOnlyTools.TOOL_SEARCH_ACTIVE_CLAUSES,
                                    searchArgs,
                                    ex.getErrorCode(),
                                    ex.getMessage()));
                    throw ex;
                } catch (RuntimeException ex) {
                    String errCode = resolveRuntimeErrorCode(ex, ErrorCode.TOOL_TIMEOUT);
                    toolCallLogs.add(
                            failedToolCall(
                                    runId,
                                    toolCallLogs.size() + 1,
                                    AssistantReadOnlyTools.TOOL_SEARCH_ACTIVE_CLAUSES,
                                    searchArgs,
                                    errCode,
                                    ex.getMessage()));
                    throw new AssistantExecutionException(
                            AssistantReadOnlyTools.TOOL_SEARCH_ACTIVE_CLAUSES,
                            errCode,
                            "知识检索工具调用失败或超时，已保留已获取的现场核实材料，可重试或直接手工拟稿",
                            ex);
                }
            }

            if (mode == AssistantRunMode.DRAFT_TASKS) {
                Map<String, Object> respArgs = Map.of("campusId", campusId.toString());
                try {
                    CampusResponderListResponse respList =
                            readOnlyTools.listCampusResponders(actor, campusId);
                    eligibleResponders = respList == null ? List.of() : respList.items();
                    toolCallLogs.add(
                            succeededToolCall(
                                    runId,
                                    toolCallLogs.size() + 1,
                                    AssistantReadOnlyTools.TOOL_LIST_CAMPUS_RESPONDERS,
                                    respArgs,
                                    Map.of("responderCount", eligibleResponders.size())));
                    if (!eligibleResponders.isEmpty()) {
                        String names =
                                eligibleResponders.stream()
                                        .map(CampusResponderVO::displayName)
                                        .collect(Collectors.joining("、"));
                        verifiedMaterials.add(
                                new AssistantVerifiedMaterialVO(
                                        "CAMPUS_RESPONDERS",
                                        campusId.toString(),
                                        "本校区合格处置人员目录（" + eligibleResponders.size() + " 人）",
                                        names));
                    }
                } catch (AssistantExecutionException ex) {
                    toolCallLogs.add(
                            failedToolCall(
                                    runId,
                                    toolCallLogs.size() + 1,
                                    AssistantReadOnlyTools.TOOL_LIST_CAMPUS_RESPONDERS,
                                    respArgs,
                                    ex.getErrorCode(),
                                    ex.getMessage()));
                    throw ex;
                } catch (RuntimeException ex) {
                    String errCode = resolveRuntimeErrorCode(ex, ErrorCode.TOOL_TIMEOUT);
                    toolCallLogs.add(
                            failedToolCall(
                                    runId,
                                    toolCallLogs.size() + 1,
                                    AssistantReadOnlyTools.TOOL_LIST_CAMPUS_RESPONDERS,
                                    respArgs,
                                    errCode,
                                    ex.getMessage()));
                    throw new AssistantExecutionException(
                            AssistantReadOnlyTools.TOOL_LIST_CAMPUS_RESPONDERS,
                            errCode,
                            "处置人员目录工具调用失败或超时，已保留已获取的现场核实材料，可重试或直接手工拟稿",
                            ex);
                }
            }

            SynthesisOutput output;
            try {
                output =
                        orchestrationPort.synthesize(
                                new SynthesisInput(
                                        mode,
                                        instruction,
                                        supplementFacts,
                                        incident,
                                        report,
                                        clauseHits,
                                        eligibleResponders));
            } catch (AssistantExecutionException ex) {
                throw ex;
            } catch (RuntimeException ex) {
                String errCode = resolveRuntimeErrorCode(ex, ErrorCode.LLM_PROVIDER_ERROR);
                throw new AssistantExecutionException(
                        STEP_SYNTHESIZE,
                        errCode,
                        "智能体模型生成失败或超时，已保留已获取的现场核实材料，可重试或转为手工拟稿",
                        ex);
            }

            return persistSucceededRun(
                    actor,
                    runId,
                    request,
                    contextType,
                    campusId,
                    mode,
                    instruction,
                    supplementFacts,
                    startedAt,
                    verifiedMaterials,
                    toolCallLogs,
                    output,
                    clauseHits,
                    eligibleResponders,
                    normalizedKey,
                    requestDigest,
                    traceId);
        } catch (AssistantExecutionException ex) {
            return persistFailedRun(
                    actor,
                    runId,
                    request,
                    contextType,
                    campusId,
                    mode,
                    instruction,
                    supplementFacts,
                    startedAt,
                    verifiedMaterials,
                    toolCallLogs,
                    ex,
                    normalizedKey,
                    requestDigest,
                    traceId);
        }
    }

    public AssistantRunResponse getRun(AuthenticatedActor actor, UUID runId) {
        if (actor == null) {
            throw BizException.unauthenticated("未检测到有效登录会话");
        }
        AssistantRunDO run = assistantRunMapper.selectById(runId);
        if (run == null || !canViewRun(actor, run)) {
            throw BizException.notFound("智能体运行记录不存在或无权查看");
        }
        List<AssistantToolCallDO> toolCalls = assistantToolCallMapper.selectByRunId(runId);
        return toRunResponse(run, toolCalls);
    }

    private CreateAssistantRunResult persistSucceededRun(
            AuthenticatedActor actor,
            UUID runId,
            CreateAssistantRunRequest request,
            AssistantContextType contextType,
            UUID campusId,
            AssistantRunMode mode,
            String instruction,
            Map<String, String> supplementFacts,
            Instant startedAt,
            List<AssistantVerifiedMaterialVO> verifiedMaterials,
            List<AssistantToolCallDO> toolCallLogs,
            SynthesisOutput output,
            List<KnowledgeSearchHitVO> clauseHits,
            List<CampusResponderVO> eligibleResponders,
            String idempotencyKey,
            String requestDigest,
            String traceId) {
        Instant completedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
        Set<UUID> allowedClauseVersionIds =
                clauseHits.stream()
                        .map(KnowledgeSearchHitVO::clauseVersionId)
                        .collect(Collectors.toSet());
        List<DraftCitationInputVO> groundedCitations =
                output.draftCitations() == null
                        ? List.of()
                        : output.draftCitations().stream()
                                .filter(
                                        c ->
                                                c != null
                                                        && c.clauseVersionId() != null
                                                        && allowedClauseVersionIds.contains(
                                                                c.clauseVersionId()))
                                .toList();

        AssistantRunResponse saved =
                transactionOperations.execute(
                        status -> {
                            List<UUID> generatedDraftIds = new ArrayList<>();
                            // Persist run row first so action_draft.source_run_id FK resolves cleanly.
                            AssistantRunDO runDO = new AssistantRunDO();
                            runDO.setId(runId);
                            runDO.setActorId(actor.accountId());
                            runDO.setParentRunId(request.parentRunId());
                            runDO.setContextType(contextType.name());
                            runDO.setContextId(request.contextId());
                            runDO.setCampusId(campusId);
                            runDO.setMode(mode.name());
                            runDO.setStatus(output.status().name());
                            runDO.setPromptText(instruction);
                            runDO.setSupplementFacts(jsonCodec.writeValueAsString(supplementFacts));
                            runDO.setSummaryText(output.summaryText());
                            runDO.setMissingFacts(
                                    jsonCodec.writeValueAsString(
                                            output.missingFacts() == null
                                                    ? List.of()
                                                    : output.missingFacts()));
                            runDO.setVerifiedMaterials(
                                    jsonCodec.writeValueAsString(verifiedMaterials));
                            runDO.setGeneratedDraftIds("[]");
                            runDO.setModelName(output.modelName());
                            runDO.setPromptVersion(output.promptVersion());
                            runDO.setPromptTokens(Math.max(0, output.promptTokens()));
                            runDO.setCompletionTokens(Math.max(0, output.completionTokens()));
                            runDO.setCreatedAt(startedAt);
                            runDO.setCompletedAt(completedAt);
                            assistantRunMapper.insertRun(runDO);

                            for (AssistantToolCallDO tc : toolCallLogs) {
                                assistantToolCallMapper.insertToolCall(tc);
                            }

                            if (mode == AssistantRunMode.DRAFT_NOTICE
                                    && output.noticeDraftPayload() != null) {
                                ActionDraftResponse created =
                                        actionDraftService.createAssistantDraft(
                                                actor,
                                                runId,
                                                NoticeAudienceResolver.ACTION_PUBLISH_NOTICE,
                                                null,
                                                output.noticeDraftPayload(),
                                                "智能体拟定定向通知草案（待管理员审阅确认）",
                                                groundedCitations,
                                                traceId);
                                generatedDraftIds.add(created.draftId());
                            } else if (mode == AssistantRunMode.DRAFT_TASKS
                                    && output.taskDispatchPayload() != null) {
                                // Guard: ensure assistant only proposed eligible campus responders
                                Set<UUID> eligibleIds =
                                        eligibleResponders.stream()
                                                .map(CampusResponderVO::accountId)
                                                .collect(Collectors.toSet());
                                boolean allEligible =
                                        output.taskDispatchPayload().items().stream()
                                                .allMatch(i -> eligibleIds.contains(i.assigneeId()));
                                if (!allEligible) {
                                    throw new AssistantExecutionException(
                                            STEP_SYNTHESIZE,
                                            ErrorCode.LLM_PROVIDER_ERROR,
                                            "智能体建议了不在本校区合格目录内的人员，已拦截草案落库");
                                }
                                ActionDraftResponse created =
                                        actionDraftService.createAssistantDraft(
                                                actor,
                                                runId,
                                                ActionDraftService.ACTION_DISPATCH_TASKS,
                                                request.contextId(),
                                                output.taskDispatchPayload(),
                                                "智能体拟定协同任务派发草案（待管理员勾选确认）",
                                                groundedCitations,
                                                traceId);
                                generatedDraftIds.add(created.draftId());
                            }

                            if (!generatedDraftIds.isEmpty()) {
                                // Update run's generatedDraftIds via a quick re-query/update or return updated DO
                                // Wait: let's update generated_draft_ids in DB too!
                                runDO.setGeneratedDraftIds(
                                        jsonCodec.writeValueAsString(generatedDraftIds));
                                updateGeneratedDraftIds(runId, runDO.getGeneratedDraftIds());
                            }

                            Map<String, Object> auditDetails = new LinkedHashMap<>();
                            auditDetails.put("runId", runId.toString());
                            auditDetails.put("mode", mode.name());
                            auditDetails.put("status", output.status().name());
                            auditDetails.put("toolCallCount", toolCallLogs.size());
                            auditDetails.put(
                                    "generatedDraftIds",
                                    generatedDraftIds.stream().map(UUID::toString).toList());
                            auditTrailService.recordFact(
                                    "ASSISTANCE",
                                    runId,
                                    1L,
                                    1,
                                    "ASSISTANT_RUN_COMPLETED",
                                    campusId,
                                    actor.accountId(),
                                    completedAt,
                                    null,
                                    output.status().name(),
                                    contextType == AssistantContextType.INCIDENT
                                            ? request.contextId()
                                            : null,
                                    null,
                                    null,
                                    actor.isDutyAdmin() ? "ADMIN" : "REPORTER",
                                    jsonCodec.writeValueAsString(auditDetails));

                            if (idempotencyKey != null) {
                                commandReceiptService.recordReceipt(
                                        actor.accountId(),
                                        OP_CREATE_ASSISTANT_RUN,
                                        idempotencyKey,
                                        requestDigest,
                                        null,
                                        runId,
                                        jsonCodec.writeValueAsString(
                                                Map.of(
                                                        "runId",
                                                        runId.toString(),
                                                        "status",
                                                        output.status().name())),
                                        completedAt);
                            }

                            return toRunResponse(runDO, toolCallLogs);
                        });
        return new CreateAssistantRunResult(saved, false);
    }

    private void updateGeneratedDraftIds(UUID runId, String generatedDraftIdsJson) {
        assistantRunMapper.updateGeneratedDraftIds(runId, generatedDraftIdsJson);
    }

    private CreateAssistantRunResult persistFailedRun(
            AuthenticatedActor actor,
            UUID runId,
            CreateAssistantRunRequest request,
            AssistantContextType contextType,
            UUID campusId,
            AssistantRunMode mode,
            String instruction,
            Map<String, String> supplementFacts,
            Instant startedAt,
            List<AssistantVerifiedMaterialVO> verifiedMaterials,
            List<AssistantToolCallDO> toolCallLogs,
            AssistantExecutionException ex,
            String idempotencyKey,
            String requestDigest,
            String traceId) {
        Instant completedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
        AssistantRunResponse saved =
                transactionOperations.execute(
                        status -> {
                            AssistantRunDO runDO = new AssistantRunDO();
                            runDO.setId(runId);
                            runDO.setActorId(actor.accountId());
                            runDO.setParentRunId(request.parentRunId());
                            runDO.setContextType(contextType.name());
                            runDO.setContextId(request.contextId());
                            runDO.setCampusId(campusId);
                            runDO.setMode(mode.name());
                            runDO.setStatus(AssistantRunStatus.FAILED.name());
                            runDO.setPromptText(instruction);
                            runDO.setSupplementFacts(jsonCodec.writeValueAsString(supplementFacts));
                            runDO.setSummaryText(
                                    "智能体执行在步骤 "
                                            + ex.getFailureStep()
                                            + " 中断（"
                                            + ex.getErrorCode()
                                            + "），已保留此前核实材料，可携带 parentRunId 重试或直接转为手工拟稿。");
                            runDO.setMissingFacts("[]");
                            runDO.setVerifiedMaterials(
                                    jsonCodec.writeValueAsString(verifiedMaterials));
                            runDO.setGeneratedDraftIds("[]");
                            runDO.setModelName(properties.getModelName());
                            runDO.setPromptVersion(properties.getPromptVersion());
                            runDO.setPromptTokens(0);
                            runDO.setCompletionTokens(0);
                            runDO.setFailureStep(ex.getFailureStep());
                            runDO.setErrorCode(ex.getErrorCode());
                            runDO.setErrorMessage(ex.getMessage());
                            runDO.setCreatedAt(startedAt);
                            runDO.setCompletedAt(completedAt);
                            assistantRunMapper.insertRun(runDO);

                            for (AssistantToolCallDO tc : toolCallLogs) {
                                assistantToolCallMapper.insertToolCall(tc);
                            }

                            if (idempotencyKey != null) {
                                commandReceiptService.recordReceipt(
                                        actor.accountId(),
                                        OP_CREATE_ASSISTANT_RUN,
                                        idempotencyKey,
                                        requestDigest,
                                        null,
                                        runId,
                                        jsonCodec.writeValueAsString(
                                                Map.of(
                                                        "runId",
                                                        runId.toString(),
                                                        "status",
                                                        AssistantRunStatus.FAILED.name(),
                                                        "errorCode",
                                                        ex.getErrorCode())),
                                        completedAt);
                            }

                            return toRunResponse(runDO, toolCallLogs);
                        });

        auditTrailService.recordAttempt(
                traceId,
                actor.accountId(),
                campusId,
                OP_CREATE_ASSISTANT_RUN,
                request.contextId(),
                null,
                "FAILED",
                ex.getErrorCode());

        return new CreateAssistantRunResult(saved, false);
    }

    private AssistantToolCallDO succeededToolCall(
            UUID runId,
            int sequence,
            String toolName,
            Map<String, Object> sanitizedArgs,
            Map<String, Object> resultSummary) {
        AssistantToolCallDO tc = new AssistantToolCallDO();
        tc.setId(UUID.randomUUID());
        tc.setRunId(runId);
        tc.setSequence(sequence);
        tc.setToolName(toolName);
        tc.setSanitizedArgs(jsonCodec.writeValueAsString(sanitizedArgs));
        tc.setOutcome("SUCCEEDED");
        tc.setResultSummary(jsonCodec.writeValueAsString(resultSummary));
        tc.setOccurredAt(clock.instant().truncatedTo(ChronoUnit.MICROS));
        return tc;
    }

    private AssistantToolCallDO failedToolCall(
            UUID runId,
            int sequence,
            String toolName,
            Map<String, Object> sanitizedArgs,
            String errorCode,
            String errorMessage) {
        AssistantToolCallDO tc = new AssistantToolCallDO();
        tc.setId(UUID.randomUUID());
        tc.setRunId(runId);
        tc.setSequence(sequence);
        tc.setToolName(toolName);
        tc.setSanitizedArgs(jsonCodec.writeValueAsString(sanitizedArgs));
        tc.setOutcome("FAILED");
        tc.setResultSummary("{}");
        tc.setErrorCode(errorCode);
        tc.setErrorMessage(truncate(errorMessage, 500));
        tc.setOccurredAt(clock.instant().truncatedTo(ChronoUnit.MICROS));
        return tc;
    }

    private AssistantRunResponse toRunResponse(
            AssistantRunDO run, List<AssistantToolCallDO> toolCalls) {
        List<AssistantMissingFactVO> missingFacts =
                jsonCodec.readList(run.getMissingFacts(), AssistantMissingFactVO.class);
        List<AssistantVerifiedMaterialVO> verifiedMaterials =
                jsonCodec.readList(run.getVerifiedMaterials(), AssistantVerifiedMaterialVO.class);
        List<UUID> draftIds =
                jsonCodec.readList(run.getGeneratedDraftIds(), String.class).stream()
                        .map(UUID::fromString)
                        .toList();
        List<AssistantToolCallVO> toolCallVos =
                toolCalls.stream()
                        .map(
                                tc ->
                                        new AssistantToolCallVO(
                                                tc.getSequence(),
                                                tc.getToolName(),
                                                jsonCodec.readMap(tc.getSanitizedArgs()),
                                                tc.getOutcome(),
                                                jsonCodec.readMap(tc.getResultSummary()),
                                                tc.getErrorCode(),
                                                tc.getErrorMessage(),
                                                formatUtc(tc.getOccurredAt())))
                        .toList();
        return new AssistantRunResponse(
                run.getId(),
                run.getActorId(),
                run.getParentRunId(),
                run.getContextType(),
                run.getContextId(),
                run.getCampusId(),
                run.getMode(),
                run.getStatus(),
                run.getSummaryText(),
                missingFacts,
                verifiedMaterials,
                toolCallVos,
                draftIds,
                run.getModelName(),
                run.getPromptVersion(),
                new AssistantUsageVO(
                        run.getPromptTokens() == null ? 0 : run.getPromptTokens(),
                        run.getCompletionTokens() == null ? 0 : run.getCompletionTokens()),
                run.getFailureStep(),
                run.getErrorCode(),
                run.getErrorMessage(),
                formatUtc(run.getCreatedAt()),
                formatUtc(run.getCompletedAt()));
    }

    private static boolean canViewRun(AuthenticatedActor actor, AssistantRunDO run) {
        if (actor.accountId().equals(run.getActorId())) {
            return true;
        }
        return actor.isDutyAdmin() && actor.hasCampusGrant(run.getCampusId());
    }

    private static void validateRoleAndMode(
            AuthenticatedActor actor, AssistantContextType contextType, AssistantRunMode mode) {
        if (actor.isResponder()) {
            throw BizException.forbidden("处置人员无权发起智能体编排运行");
        }
        if (mode == AssistantRunMode.REPORT_FOLLOW_UP) {
            if (contextType != AssistantContextType.REPORT) {
                throw BizException.validationError("REPORT_FOLLOW_UP 模式必须绑定 contextType = REPORT");
            }
            return;
        }
        if (!actor.isDutyAdmin()) {
            throw BizException.forbidden("仅值班管理员可发起事件整理或通知/任务拟稿运行");
        }
        if (contextType != AssistantContextType.INCIDENT) {
            throw BizException.validationError(mode.name() + " 模式必须绑定 contextType = INCIDENT");
        }
    }

    private static AssistantContextType parseContextType(String raw) {
        try {
            return AssistantContextType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (Exception ex) {
            throw BizException.validationError("contextType 必须为 INCIDENT 或 REPORT");
        }
    }

    private static AssistantRunMode parseMode(String raw) {
        try {
            return AssistantRunMode.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (Exception ex) {
            throw BizException.validationError(
                    "mode 必须为 INCIDENT_TRIAGE、DRAFT_NOTICE、DRAFT_TASKS 或 REPORT_FOLLOW_UP");
        }
    }

    private static Map<String, String> normalizeSupplementFacts(Map<String, String> raw) {
        if (raw == null || raw.isEmpty()) {
            return Map.of();
        }
        if (raw.size() > 20) {
            throw BizException.validationError("supplementFacts 最多包含 20 项");
        }
        Map<String, String> cleaned = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : raw.entrySet()) {
            if (entry.getKey() == null || entry.getKey().isBlank()) {
                continue;
            }
            String key = entry.getKey().trim();
            String value = entry.getValue() == null ? "" : entry.getValue().trim();
            if (key.length() > 64 || value.length() > 500) {
                throw BizException.validationError("supplementFacts 键长度 ≤ 64、值长度 ≤ 500");
            }
            if (!value.isEmpty()) {
                cleaned.put(key, value);
            }
        }
        return Map.copyOf(cleaned);
    }

    private static String normalizeOptionalKey(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.length() > 128) {
            throw BizException.validationError("Idempotency-Key 长度不能超过 128 字符");
        }
        return trimmed;
    }

    private String computeRunRequestDigest(
            AssistantContextType contextType,
            UUID contextId,
            AssistantRunMode mode,
            String instruction,
            UUID parentRunId,
            Map<String, String> supplementFacts) {
        String canonical =
                "ASSISTANT_RUN:v1|"
                        + contextType.name()
                        + "|"
                        + contextId
                        + "|"
                        + mode.name()
                        + "|"
                        + instruction
                        + "|"
                        + (parentRunId == null ? "" : parentRunId)
                        + "|"
                        + jsonCodec.writeValueAsString(supplementFacts);
        return TokenDigester.sha256Hex(canonical);
    }

    private static String buildIncidentSearchQuery(
            IncidentDetailResponse incident, String instruction) {
        StringBuilder sb = new StringBuilder();
        sb.append(incident.locationSummary());
        for (IncidentLinkedReportVO r : incident.linkedReports()) {
            sb.append(' ').append(r.description());
        }
        if (!instruction.isBlank()) {
            sb.append(' ').append(instruction);
        }
        return truncate(sb.toString().trim(), 200);
    }

    private static String buildReportSearchQuery(ReportDetailResponse report, String instruction) {
        String base = report.location() + " " + report.description() + " " + instruction;
        return truncate(base.trim(), 200);
    }

    private static String resolveRuntimeErrorCode(Throwable ex, String defaultCode) {
        Throwable cursor = ex;
        while (cursor != null) {
            String msg = cursor.getMessage();
            if (msg != null && msg.toLowerCase(Locale.ROOT).contains("timeout")) {
                return defaultCode.equals(ErrorCode.TOOL_TIMEOUT)
                        ? ErrorCode.TOOL_TIMEOUT
                        : ErrorCode.LLM_TIMEOUT;
            }
            cursor = cursor.getCause();
        }
        return defaultCode;
    }

    private static String truncate(String value, int maxLen) {
        if (value == null) {
            return "";
        }
        return value.length() <= maxLen ? value : value.substring(0, maxLen - 1) + "…";
    }

    private static String formatUtc(Instant instant) {
        return DateTimeFormatter.ISO_INSTANT.format(instant);
    }
}
