package com.campuswatch.module.assistance.service;

import com.campuswatch.framework.common.security.ActorRole;
import com.campuswatch.module.assistance.config.AssistantProperties;
import com.campuswatch.module.assistance.controller.vo.AssistantMissingFactVO;
import com.campuswatch.module.confirmation.controller.vo.DraftCitationInputVO;
import com.campuswatch.module.confirmation.controller.vo.NoticeDraftPayloadVO;
import com.campuswatch.module.confirmation.controller.vo.TaskDispatchDraftPayloadVO;
import com.campuswatch.module.confirmation.controller.vo.TaskDraftItemVO;
import com.campuswatch.module.identity.controller.vo.CampusResponderVO;
import com.campuswatch.module.incident.controller.vo.IncidentDetailResponse;
import com.campuswatch.module.incident.controller.vo.IncidentLinkedReportVO;
import com.campuswatch.module.incident.controller.vo.ReportDetailResponse;
import com.campuswatch.module.knowledge.controller.vo.KnowledgeSearchHitVO;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Deterministic offline assistant adapter for CI and local testing without external LLM keys.
 * Strictly respects authorized tool outputs, produces separate notice and task drafts, never
 * fabricates out-of-scope responders, and never performs risk grading or incident closure.
 */
@Component
@ConditionalOnProperty(
        prefix = "campuswatch.assistant",
        name = "mode",
        havingValue = "deterministic",
        matchIfMissing = true)
public class DeterministicAssistantAdapter implements AssistantOrchestrationPort {

    private final AssistantProperties properties;

    public DeterministicAssistantAdapter(AssistantProperties properties) {
        this.properties = properties;
    }

    @Override
    public SynthesisOutput synthesize(SynthesisInput input) {
        return switch (input.mode()) {
            case REPORT_FOLLOW_UP -> synthesizeReportFollowUp(input);
            case INCIDENT_TRIAGE -> synthesizeIncidentTriage(input);
            case DRAFT_NOTICE -> synthesizeNoticeDraft(input);
            case DRAFT_TASKS -> synthesizeTaskDraft(input);
        };
    }

    private SynthesisOutput synthesizeReportFollowUp(SynthesisInput input) {
        ReportDetailResponse report = input.report();
        String combinedText = buildReportCombinedText(report, input.instruction(), input.supplementFacts());
        boolean fireLike = containsAny(combinedText, "火", "烟", "焦糊", "明火", "起火", "烧焦");
        boolean floodLike = containsAny(combinedText, "积水", "暴雨", "降雨", "淹", "地下通道", "排水");

        List<AssistantMissingFactVO> missing = new ArrayList<>();
        if (fireLike) {
            if (!hasFactOrText(
                    combinedText, input.supplementFacts(), "floorOrRoom", "楼", "层", "室", "教室", "实验室")) {
                missing.add(
                        new AssistantMissingFactVO(
                                "floorOrRoom",
                                "具体楼宇与楼层/房间号",
                                "请补充疑似烟味或焦糊味所在的具体楼栋名称、楼层或相邻房间号，便于值班员定向核实。",
                                true));
            }
            if (!hasFactOrText(
                    combinedText,
                    input.supplementFacts(),
                    "visibleFlameOrSmoke",
                    "明火",
                    "浓烟",
                    "白烟",
                    "黑烟",
                    "无明火",
                    "未见明火")) {
                missing.add(
                        new AssistantMissingFactVO(
                                "visibleFlameOrSmoke",
                                "是否可见明火或浓烟",
                                "现场是否观察到明火、可见烟雾颜色或刺鼻焦糊味？当前是否持续增强？",
                                true));
            }
            if (!hasFactOrText(
                    combinedText, input.supplementFacts(), "personnelSafety", "疏散", "滞留", "人员", "安全")) {
                missing.add(
                        new AssistantMissingFactVO(
                                "personnelSafety",
                                "现场人员通行与疏散情况",
                                "周边是否仍有师生上课或滞留？是否已远离气味来源区域？",
                                false));
            }
        } else if (floodLike) {
            if (!hasFactOrText(
                    combinedText, input.supplementFacts(), "waterDepth", "脚踝", "厘米", "cm", "台阶", "漫过", "膝")) {
                missing.add(
                        new AssistantMissingFactVO(
                                "waterDepth",
                                "积水大致深度",
                                "请补充当前积水大致深度（如没过脚踝/台阶高度），以便评估封控与抽排需求。",
                                true));
            }
            if (!hasFactOrText(
                    combinedText, input.supplementFacts(), "passability", "通行", "滞留", "封", "绕行", "阻断")) {
                missing.add(
                        new AssistantMissingFactVO(
                                "passability",
                                "现场通行受阻情况",
                                "该点位目前是否仍可通行，是否有师生滞留或排水口堵塞现象？",
                                true));
            }
        } else {
            if (report.description().trim().length() < 15
                    && (input.instruction() == null || input.instruction().isBlank())) {
                missing.add(
                        new AssistantMissingFactVO(
                                "sceneDetails",
                                "现场关键现象与影响范围",
                                "请补充更具体的现场异常表现、持续时间及周边受影响范围。",
                                true));
            }
            if (report.attachments().isEmpty()
                    && report.supplements().stream().allMatch(s -> s.attachments().isEmpty())
                    && !hasFactOrText(combinedText, input.supplementFacts(), "photoNote", "照片", "无图", "无法拍摄")) {
                missing.add(
                        new AssistantMissingFactVO(
                                "photoNote",
                                "现场照片或无法拍摄原因（可选）",
                                "如在确保安全的前提下方便拍摄，可补传现场照片；若不便拍摄请简述原因。",
                                false));
            }
        }

        boolean hasRequiredMissing = missing.stream().anyMatch(AssistantMissingFactVO::required);
        AssistantRunStatus status =
                hasRequiredMissing
                        ? AssistantRunStatus.NEEDS_CLARIFICATION
                        : AssistantRunStatus.COMPLETED;

        StringBuilder summary = new StringBuilder();
        summary.append("已基于您本人提交的上报（")
                .append(report.occurredCampusName())
                .append(" · ")
                .append(report.location())
                .append("）进行信息完整性核对（仅读取您本人上报，不涉及其他上报人材料）。");
        if (hasRequiredMissing) {
            summary.append("\n当前仍缺少影响处置判断的关键事实，建议按下列追问补充至您的上报记录：");
            for (AssistantMissingFactVO mf : missing) {
                summary.append("\n- ").append(mf.label()).append("：").append(mf.prompt());
            }
        } else {
            summary.append("\n关键现场事实已较为清晰，值班管理员将结合现场核实情况推进审核与处置。");
        }

        String text = summary.toString();
        return new SynthesisOutput(
                status,
                text,
                List.copyOf(missing),
                null,
                null,
                List.of(),
                properties.getModelName(),
                properties.getPromptVersion(),
                estimateTokens(combinedText),
                estimateTokens(text));
    }

    private SynthesisOutput synthesizeIncidentTriage(SynthesisInput input) {
        IncidentDetailResponse incident = input.incident();
        String combined = buildIncidentText(incident, input.instruction(), input.supplementFacts());
        List<AssistantMissingFactVO> missing = new ArrayList<>();

        boolean fireLike = containsAny(combined, "火", "烟", "焦糊", "明火");
        if (fireLike && !containsAny(combined, "核实", "明火", "无明火", "未发现")) {
            missing.add(
                    new AssistantMissingFactVO(
                            "verificationResult",
                            "现场核实结论",
                            "当前疑似火情尚未见现场核实结果，建议先安排核实并补充核实材料；智能体不会代替管理员定级或结案。",
                            true));
        }

        StringBuilder summary = new StringBuilder();
        summary.append("【事件现场整理】")
                .append(incident.campusName())
                .append(" · ")
                .append(incident.locationSummary())
                .append("（当前阶段：")
                .append(incident.phase())
                .append("，当前风险等级：")
                .append(incident.currentRisk() == null ? "待人工定级" : incident.currentRisk())
                .append("，已归并 ")
                .append(incident.linkedReports().size())
                .append(" 份现场上报）。");

        for (int i = 0; i < incident.linkedReports().size(); i++) {
            IncidentLinkedReportVO r = incident.linkedReports().get(i);
            summary.append("\n")
                    .append(i + 1)
                    .append(". [")
                    .append(r.location())
                    .append("] ")
                    .append(truncate(r.description(), 120));
        }

        if (!input.clauseHits().isEmpty()) {
            summary.append("\n【已检索现行有效预案条款】共命中 ").append(input.clauseHits().size()).append(" 条：");
            for (KnowledgeSearchHitVO hit : input.clauseHits()) {
                summary.append("\n- 《")
                        .append(hit.sourceTitle())
                        .append("》v")
                        .append(hit.edition())
                        .append(" · ")
                        .append(hit.locator());
            }
        } else {
            summary.append("\n【提示】未检索到直接匹配的现行有效条款，请结合人工核实与线下制度判断。");
        }

        summary.append("\n【人工把关提醒】本整理仅作只读参考，不产生任何正式通知、定级、任务或结案写入。");
        if (incident.currentRisk() == null) {
            summary.append("如需派发正式任务，请先由管理员人工确认事件风险等级。");
        }

        AssistantRunStatus status =
                missing.stream().anyMatch(AssistantMissingFactVO::required)
                        ? AssistantRunStatus.NEEDS_CLARIFICATION
                        : AssistantRunStatus.COMPLETED;
        String text = summary.toString();
        return new SynthesisOutput(
                status,
                text,
                List.copyOf(missing),
                null,
                null,
                List.of(),
                properties.getModelName(),
                properties.getPromptVersion(),
                estimateTokens(combined),
                estimateTokens(text));
    }

    private SynthesisOutput synthesizeNoticeDraft(SynthesisInput input) {
        IncidentDetailResponse incident = input.incident();
        String combined = buildIncidentText(incident, input.instruction(), input.supplementFacts());
        boolean floodLike = containsAny(combined, "积水", "暴雨", "降雨", "地下通道", "防汛");
        boolean fireLike = containsAny(combined, "火", "烟", "焦糊", "消防");

        String noticeKind = (floodLike || fireLike) ? "WARNING" : "GENERAL";
        String title =
                floodLike
                        ? incident.campusName() + "防汛积水绕行安全提醒"
                        : (fireLike
                                ? incident.campusName() + "教学楼异常气味核查安全提醒"
                                : incident.campusName() + "校园安全现场处置提醒");

        StringBuilder body = new StringBuilder();
        body.append("各位师生及值班处置人员：\n");
        body.append("经接报，")
                .append(incident.campusName())
                .append(incident.locationSummary())
                .append("出现安全异常情况（当前已汇总 ")
                .append(incident.linkedReports().size())
                .append(" 份现场反映）。");
        if (floodLike) {
            body.append("请经过该区域的师生注意避让低洼积水通道、按现场指引绕行安全通道，如发现积水加深请继续通过移动端上报。");
        } else if (fireLike) {
            body.append("保卫与值班人员正在赶赴现场核实情况，请周边师生保持冷静、远离疑似异常区域并听从现场安全指引。");
        } else {
            body.append("值班人员已介入核查处置，请周边师生注意通行安全并配合现场指引。");
        }
        if (!input.clauseHits().isEmpty()) {
            KnowledgeSearchHitVO top = input.clauseHits().get(0);
            body.append("\n参考现行预案：《")
                    .append(top.sourceTitle())
                    .append("》（v")
                    .append(top.edition())
                    .append("，")
                    .append(top.locator())
                    .append("）。");
        }

        NoticeDraftPayloadVO noticePayload =
                new NoticeDraftPayloadVO(
                        noticeKind,
                        "INITIAL",
                        title,
                        body.toString(),
                        List.of(incident.campusId()),
                        List.of(ActorRole.STUDENT_STAFF, ActorRole.RESPONDER),
                        true);

        List<DraftCitationInputVO> citations =
                extractCitations(input.clauseHits(), "通知正文与安全避险指引依据现行有效校园应急预案条款");

        String summary =
                "已独立拟定 1 份定向通知草案（"
                        + title
                        + "，适用范围："
                        + incident.campusName()
                        + "），并附带 "
                        + citations.size()
                        + " 条现行条款引用。当前仅保存为待审草案，正式通知投递增量为 0，请管理员审阅、确认后再正式发布。";

        return new SynthesisOutput(
                AssistantRunStatus.COMPLETED,
                summary,
                List.of(),
                noticePayload,
                null,
                citations,
                properties.getModelName(),
                properties.getPromptVersion(),
                estimateTokens(combined),
                estimateTokens(summary + body));
    }

    private SynthesisOutput synthesizeTaskDraft(SynthesisInput input) {
        IncidentDetailResponse incident = input.incident();
        List<CampusResponderVO> responders = input.eligibleResponders();
        String combined = buildIncidentText(incident, input.instruction(), input.supplementFacts());

        if (responders.isEmpty()) {
            AssistantMissingFactVO mf =
                    new AssistantMissingFactVO(
                            "eligibleResponders",
                            "本校区合格处置人员",
                            incident.campusName() + "当前无启用中的合格处置人员，无法自动推荐负责人，请先维护人员目录或手工拟稿。",
                            true);
            String summary =
                    incident.campusName() + "暂无可用处置人员，未能生成任务派发草案（正式任务增量为 0）。";
            return new SynthesisOutput(
                    AssistantRunStatus.NEEDS_CLARIFICATION,
                    summary,
                    List.of(mf),
                    null,
                    null,
                    List.of(),
                    properties.getModelName(),
                    properties.getPromptVersion(),
                    estimateTokens(combined),
                    estimateTokens(summary));
        }

        boolean floodLike = containsAny(combined, "积水", "暴雨", "降雨", "地下通道", "防汛", "排水");
        UUID firstAssignee = responders.get(0).accountId();
        UUID secondAssignee =
                responders.size() > 1 ? responders.get(1).accountId() : responders.get(0).accountId();

        List<TaskDraftItemVO> items = new ArrayList<>();
        if (floodLike) {
            items.add(
                    new TaskDraftItemVO(
                            "task-item-1",
                            "NEW",
                            incident.locationSummary() + "警戒线与绕行引导标识布设",
                            "在" + incident.locationSummary() + "设置警戒封控线并引导师生绕行安全出入口",
                            true,
                            firstAssignee,
                            "完成出入口警戒线与绕行指示牌布设，疏导滞留师生并回传现场确认照片"));
            items.add(
                    new TaskDraftItemVO(
                            "task-item-2",
                            "NEW",
                            incident.locationSummary() + "移动抽水泵清淤抽排",
                            "调派移动抽水设备完成" + incident.locationSummary() + "积水抽排与排水口清淤",
                            true,
                            secondAssignee,
                            "通道积水降至安全通行水位以下且排水口畅通，回传抽排结果说明与照片"));
        } else {
            items.add(
                    new TaskDraftItemVO(
                            "task-item-1",
                            "NEW",
                            incident.locationSummary() + "现场警戒与安全核查",
                            "抵达" + incident.locationSummary() + "核实异常来源并做好周边人员秩序维护",
                            true,
                            firstAssignee,
                            "完成现场安全排查并回传核查结论与现场照片"));
            items.add(
                    new TaskDraftItemVO(
                            "task-item-2",
                            "NEW",
                            incident.locationSummary() + "设施排查与隐患处置",
                            "协同排查" + incident.locationSummary() + "周边设施设备安全隐患并落实防护",
                            true,
                            secondAssignee,
                            "排除或隔离现场安全隐患并回传处置确认记录"));
        }

        TaskDispatchDraftPayloadVO dispatchPayload =
                new TaskDispatchDraftPayloadVO(
                        "由智能体基于" + incident.campusName() + "现行预案与现场上报整理的协同任务草案，请管理员核对负责人、勾选执行项并人工确认后派发。",
                        List.copyOf(items));

        List<DraftCitationInputVO> citations =
                extractCitations(input.clauseHits(), "协同任务分工与验收要求依据现行有效校园应急预案关键条款");

        StringBuilder summary = new StringBuilder();
        summary.append("已结合 ")
                .append(incident.campusName())
                .append(" 现场上报（")
                .append(incident.linkedReports().size())
                .append(" 份）与现行有效预案，独立拟定 1 份含 ")
                .append(items.size())
                .append(" 项任务建议的派发草案（所推荐负责人均来自")
                .append(incident.campusName())
                .append("合格处置人员目录，附带 ")
                .append(citations.size())
                .append(" 条关键条款引用）。当前仅保存为待审草案，正式任务增量为 0。");
        if (incident.currentRisk() == null) {
            summary.append("提醒：该事件尚未人工定级，正式派发前请先完成人工风险定级。");
        }

        String text = summary.toString();
        return new SynthesisOutput(
                AssistantRunStatus.COMPLETED,
                text,
                List.of(),
                null,
                dispatchPayload,
                citations,
                properties.getModelName(),
                properties.getPromptVersion(),
                estimateTokens(combined),
                estimateTokens(text));
    }

    private List<DraftCitationInputVO> extractCitations(
            List<KnowledgeSearchHitVO> hits, String statementPrefix) {
        if (hits == null || hits.isEmpty()) {
            return List.of();
        }
        Set<UUID> seen = new LinkedHashSet<>();
        List<DraftCitationInputVO> list = new ArrayList<>();
        for (KnowledgeSearchHitVO hit : hits) {
            if (hit.clauseVersionId() == null || !seen.add(hit.clauseVersionId())) {
                continue;
            }
            String stmt =
                    truncate(
                            statementPrefix + "（" + hit.sourceTitle() + " · " + hit.locator() + "）",
                            480);
            list.add(new DraftCitationInputVO(hit.clauseVersionId(), true, stmt));
            if (list.size() >= 3) {
                break;
            }
        }
        return List.copyOf(list);
    }

    private static String buildReportCombinedText(
            ReportDetailResponse report, String instruction, Map<String, String> supplementFacts) {
        StringBuilder sb = new StringBuilder();
        sb.append(report.location()).append(' ').append(report.description());
        report.supplements().forEach(s -> sb.append(' ').append(s.content()));
        if (instruction != null) {
            sb.append(' ').append(instruction);
        }
        if (supplementFacts != null) {
            supplementFacts.forEach((k, v) -> sb.append(' ').append(k).append(':').append(v));
        }
        return sb.toString();
    }

    private static String buildIncidentText(
            IncidentDetailResponse incident,
            String instruction,
            Map<String, String> supplementFacts) {
        StringBuilder sb = new StringBuilder();
        sb.append(incident.campusName()).append(' ').append(incident.locationSummary());
        for (IncidentLinkedReportVO r : incident.linkedReports()) {
            sb.append(' ').append(r.location()).append(' ').append(r.description());
            r.supplements().forEach(s -> sb.append(' ').append(s.content()));
        }
        if (instruction != null) {
            sb.append(' ').append(instruction);
        }
        if (supplementFacts != null) {
            supplementFacts.forEach((k, v) -> sb.append(' ').append(k).append(':').append(v));
        }
        return sb.toString();
    }

    private static boolean hasFactOrText(
            String text,
            Map<String, String> supplementFacts,
            String factKey,
            String... keywords) {
        if (supplementFacts != null) {
            String val = supplementFacts.get(factKey);
            if (val != null && !val.isBlank()) {
                return true;
            }
        }
        return containsAny(text, keywords);
    }

    private static boolean containsAny(String text, String... keywords) {
        if (text == null || text.isBlank()) {
            return false;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        for (String kw : keywords) {
            if (lower.contains(kw.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private static String truncate(String value, int maxLen) {
        if (value == null) {
            return "";
        }
        return value.length() <= maxLen ? value : value.substring(0, maxLen - 1) + "…";
    }

    private static int estimateTokens(String text) {
        if (text == null || text.isBlank()) {
            return 16;
        }
        return Math.max(16, text.length() / 2);
    }
}
