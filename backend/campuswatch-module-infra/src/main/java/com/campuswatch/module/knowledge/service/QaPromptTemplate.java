package com.campuswatch.module.knowledge.service;

import com.campuswatch.module.identity.service.CampusSnapshot;
import com.campuswatch.module.knowledge.service.QaSynthesisPort.QaSynthesisInput;
import com.campuswatch.module.knowledge.service.QaSynthesisPort.RetrievedClauseCandidate;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Versioned prompt builder for grounded campus safety QA. Decoupled from business services and
 * Spring AI adapters so prompt templates can be audited and evaluated independently.
 */
public final class QaPromptTemplate {

    public static final String PROMPT_VERSION = "qa-grounded-v1";

    private QaPromptTemplate() {}

    public static String systemPrompt() {
        return """
                你是 CampusWatch 校园安全制度问答助手。你必须严格遵守以下事实约束：
                1. 只能依据下方提供的「现行有效条款候选」作答，严禁编造条款编号、版本、处置结论或未出现的规定。
                2. 预警颜色（如暴雨黄色/橙色预警）不能直接替代校园安全事件风险等级，定级须由值班管理员核实后人工确认。
                3. 缺失影响判断的必要事实（如校区或具体楼宇楼层不明）时，status 设为 NEEDS_CLARIFICATION，仅在 missingFacts 中追问必要事实，不要编造处置方案。
                4. 候选条款无法回答当前问题或均不适用时，status 设为 INSUFFICIENT_EVIDENCE，明确说明证据缺口，claims 和 citations 为空数组。
                5. 若两份及以上现行有效条款存在直接冲突，status 设为 CONFLICT，不得擅自择一，须在 conflictGroups 与 claims 中并列双方来源并在 citation 中标明 conflictSide（SIDE_A / SIDE_B），提示值班管理员人工采信。
                6. 正常作答时 status 设为 ANSWERED，每条制度判断放入 claims，并在 citations 中精确引用候选中的 clauseVersionId 与 chunkId。
                7. 严格输出单个 JSON 对象（不要输出 Markdown 代码块标记），字段：
                   {
                     "status": "ANSWERED|NEEDS_CLARIFICATION|INSUFFICIENT_EVIDENCE|CONFLICT",
                     "answerText": "中文完整回答",
                     "claims": [
                       {
                         "claimNo": 1,
                         "statement": "单项陈述",
                         "supported": true,
                         "evidenceStatus": "SUPPORTED|UNSUPPORTED|CONFLICTING",
                         "citations": [
                           {
                             "chunkId": "UUID",
                             "clauseVersionId": "UUID",
                             "startOffset": 0,
                             "endOffset": 40,
                             "quotedText": "原文摘录",
                             "conflictSide": null
                           }
                         ]
                       }
                     ],
                     "missingFacts": [
                       {"field": "location", "label": "具体位置", "prompt": "请补充具体楼宇与楼层", "required": true}
                     ],
                     "conflictSummary": null,
                     "conflictGroups": [
                       {"topic": "冲突主题", "sideALabel": "来源A", "sideBLabel": "来源B", "clauseVersionIds": ["UUID-A", "UUID-B"]}
                     ]
                   }
                """;
    }

    public static String userPrompt(QaSynthesisInput input) {
        StringBuilder sb = new StringBuilder();
        sb.append("【适用校区范围】");
        if (input.scopeCampuses() == null || input.scopeCampuses().isEmpty()) {
            sb.append("未指定\n");
        } else {
            sb.append(
                            input.scopeCampuses().stream()
                                    .map(c -> c.name() + "(" + c.code() + ")")
                                    .collect(Collectors.joining("、")))
                    .append("\n");
        }

        sb.append("【用户问题】\n").append(input.question()).append("\n");

        if (input.supplementFacts() != null && !input.supplementFacts().isEmpty()) {
            sb.append("【补充现场事实】\n");
            for (Map.Entry<String, String> entry : input.supplementFacts().entrySet()) {
                sb.append("- ").append(entry.getKey()).append(": ").append(entry.getValue()).append("\n");
            }
        }

        sb.append("【现行有效条款候选】\n");
        if (input.candidates() == null || input.candidates().isEmpty()) {
            sb.append("(无匹配的有效条款)\n");
        } else {
            int idx = 1;
            for (RetrievedClauseCandidate c : input.candidates()) {
                sb.append("[候选 ").append(idx++).append("]\n");
                sb.append("clauseVersionId: ").append(c.clauseVersionId()).append("\n");
                sb.append("chunkId: ").append(c.chunkId()).append("\n");
                sb.append("sourceTitle: ")
                        .append(c.sourceTitle())
                        .append(" (edition: ")
                        .append(c.edition())
                        .append(", sourceCode: ")
                        .append(c.sourceCode())
                        .append(")\n");
                sb.append("locator: ").append(c.locator()).append("\n");
                sb.append("offsets: ")
                        .append(c.startOffset())
                        .append("..")
                        .append(c.endOffset())
                        .append(", score: ")
                        .append(String.format("%.4f", c.score()))
                        .append("\n");
                sb.append("originalText: ").append(c.chunkContent()).append("\n\n");
            }
        }
        return sb.toString();
    }
}
