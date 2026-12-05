package com.campuswatch.module.assistance.service;

import com.campuswatch.module.assistance.controller.vo.AssistantMissingFactVO;
import com.campuswatch.module.confirmation.controller.vo.DraftCitationInputVO;
import com.campuswatch.module.confirmation.controller.vo.NoticeDraftPayloadVO;
import com.campuswatch.module.confirmation.controller.vo.TaskDispatchDraftPayloadVO;
import com.campuswatch.module.identity.controller.vo.CampusResponderVO;
import com.campuswatch.module.incident.controller.vo.IncidentDetailResponse;
import com.campuswatch.module.incident.controller.vo.ReportDetailResponse;
import com.campuswatch.module.knowledge.controller.vo.KnowledgeSearchHitVO;
import java.util.List;
import java.util.Map;

/**
 * Synthesis port transforming authorized read-only tool outputs into summaries, follow-up
 * questions, or draft payloads. Never writes formal business records.
 */
public interface AssistantOrchestrationPort {

    record SynthesisInput(
            AssistantRunMode mode,
            String instruction,
            Map<String, String> supplementFacts,
            IncidentDetailResponse incident,
            ReportDetailResponse report,
            List<KnowledgeSearchHitVO> clauseHits,
            List<CampusResponderVO> eligibleResponders) {}

    record SynthesisOutput(
            AssistantRunStatus status,
            String summaryText,
            List<AssistantMissingFactVO> missingFacts,
            NoticeDraftPayloadVO noticeDraftPayload,
            TaskDispatchDraftPayloadVO taskDispatchPayload,
            List<DraftCitationInputVO> draftCitations,
            String modelName,
            String promptVersion,
            int promptTokens,
            int completionTokens) {}

    SynthesisOutput synthesize(SynthesisInput input);
}
