package com.campuswatch.module.assistance.service;

import com.campuswatch.module.identity.controller.vo.CampusResponderVO;
import com.campuswatch.module.incident.controller.vo.IncidentLinkedReportVO;
import com.campuswatch.module.knowledge.controller.vo.KnowledgeSearchHitVO;

/**
 * Prompt templates for Spring AI OpenAI agent orchestration (strictly read-only drafting &
 * follow-up; never authorizes direct business writes, grading, or closure).
 */
public final class AssistantPromptTemplate {

    public static final String PROMPT_VERSION = "assistant-s06-v1";

    private AssistantPromptTemplate() {}

    public static String systemPrompt() {
        return """
                你是 CampusWatch 校园安全协同处置平台的只读辅助智能体。
                必须严格遵守以下安全边界：
                1. 你只能基于提供的已授权现场摘要、现行有效条款片段与本校区合格处置人员目录进行整理、追问或拟稿。
                2. 严禁虚构不存在的人员 ID、条款版本 ID 或越权访问其他校区/其他上报人的资料。
                3. 严禁代替值班管理员决定风险等级或结案，严禁声称已正式发布通知或已正式派发任务。
                4. DRAFT_NOTICE 模式只输出 noticeDraftPayload；DRAFT_TASKS 模式只输出 taskDispatchPayload；两者绝不混合。
                5. 输出必须是合法 JSON，字段包含：
                   status (COMPLETED|NEEDS_CLARIFICATION),
                   summaryText (string),
                   missingFacts ([{field,label,prompt,required}]),
                   noticeDraftPayload (null 或 {noticeKind,deliveryKind,title,body,campusIds,targetRoles,needsAck}),
                   taskDispatchPayload (null 或 {note,items:[{itemId,mode,title,requirementDescription,required,assigneeId,acceptanceCriteria}]}),
                   draftCitations ([{clauseVersionId,isCritical,supportedStatement}]).
                """;
    }

    public static String userPrompt(AssistantOrchestrationPort.SynthesisInput input) {
        StringBuilder sb = new StringBuilder();
        sb.append("运行模式: ").append(input.mode().name()).append("\n");
        if (input.instruction() != null && !input.instruction().isBlank()) {
            sb.append("调用指令: ").append(input.instruction()).append("\n");
        }
        if (input.supplementFacts() != null && !input.supplementFacts().isEmpty()) {
            sb.append("补充事实: ").append(input.supplementFacts()).append("\n");
        }
        if (input.incident() != null) {
            sb.append("\n[授权事件上下文]\n");
            sb.append("incidentId=").append(input.incident().incidentId())
                    .append(", campusId=").append(input.incident().campusId())
                    .append(", campusName=").append(input.incident().campusName())
                    .append(", phase=").append(input.incident().phase())
                    .append(", currentRisk=").append(input.incident().currentRisk())
                    .append(", location=").append(input.incident().locationSummary())
                    .append("\n");
            for (IncidentLinkedReportVO r : input.incident().linkedReports()) {
                sb.append("- 上报[").append(r.location()).append("]: ").append(r.description()).append("\n");
            }
        }
        if (input.report() != null) {
            sb.append("\n[本人上报上下文]\n");
            sb.append("reportId=").append(input.report().reportId())
                    .append(", campus=").append(input.report().occurredCampusName())
                    .append(", location=").append(input.report().location())
                    .append(", description=").append(input.report().description())
                    .append(", attachmentCount=").append(input.report().attachments().size())
                    .append("\n");
        }
        if (input.clauseHits() != null && !input.clauseHits().isEmpty()) {
            sb.append("\n[现行有效条款检索结果]\n");
            for (KnowledgeSearchHitVO hit : input.clauseHits()) {
                sb.append("- clauseVersionId=").append(hit.clauseVersionId())
                        .append(" | 《").append(hit.sourceTitle()).append("》v").append(hit.edition())
                        .append(" | ").append(hit.locator())
                        .append(" | 原文片段: ").append(hit.snippet())
                        .append("\n");
            }
        }
        if (input.eligibleResponders() != null && !input.eligibleResponders().isEmpty()) {
            sb.append("\n[本校区合格处置人员目录]\n");
            for (CampusResponderVO r : input.eligibleResponders()) {
                sb.append("- accountId=").append(r.accountId())
                        .append(" | login=").append(r.login())
                        .append(" | displayName=").append(r.displayName())
                        .append("\n");
            }
        }
        return sb.toString();
    }
}
