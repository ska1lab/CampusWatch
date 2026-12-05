package com.campuswatch.server.eval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.campuswatch.module.identity.service.CampusSnapshot;
import com.campuswatch.module.knowledge.config.KnowledgeProperties;
import com.campuswatch.module.knowledge.service.QaAnswerStatus;
import com.campuswatch.module.knowledge.service.QaSynthesisPort.QaSynthesisInput;
import com.campuswatch.module.knowledge.service.QaSynthesisPort.QaSynthesisOutput;
import com.campuswatch.module.knowledge.service.QaSynthesisPort.RetrievedClauseCandidate;
import com.campuswatch.server.knowledge.SpringAiQaSynthesisAdapter;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.ObjectMapper;
import org.springframework.ai.chat.model.ChatModel;

/**
 * Local-only real-LLM evaluation harness for S05 R雨 & R火 benchmark cases.
 * Excluded from default CI via {@code @Tag("llm-eval")}; run explicitly with:
 * {@code OPENAI_API_KEY=... ./mvnw -B test -Dgroups=llm-eval}
 */
@Tag("llm-eval")
@SpringBootTest
@TestPropertySource(
        properties = {
            "campuswatch.knowledge.qa-mode=openai",
            "spring.flyway.enabled=false",
            "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration"
        })
class KnowledgeQaLlmEvalTest {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeQaLlmEvalTest.class);
    private static final UUID EAST_ID = UUID.fromString("11111111-1111-4111-8111-000000000001");
    private static final CampusSnapshot EAST =
            new CampusSnapshot(EAST_ID, "EAST", "东校区", "Asia/Shanghai", 1L);

    @Autowired(required = false)
    private ChatModel chatModel;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void evaluateRainAndFireGroundedQaBenchmarks() {
        String apiKey = System.getenv("OPENAI_API_KEY");
        assumeTrue(
                apiKey != null && !apiKey.isBlank() && !"placeholder-key".equals(apiKey),
                "Skipping real LLM eval because OPENAI_API_KEY is not configured");
        assumeTrue(chatModel != null, "ChatModel bean is required for llm-eval");

        SpringAiQaSynthesisAdapter adapter =
                new SpringAiQaSynthesisAdapter(chatModel, objectMapper, new KnowledgeProperties());

        // R雨: Active flood clauses (no expired clauses passed after scope/validity filter)
        UUID art1Clause = UUID.randomUUID();
        UUID art2Clause = UUID.randomUUID();
        List<RetrievedClauseCandidate> rainCandidates =
                List.of(
                        candidate(
                                art1Clause,
                                "FLOOD-EAST-PLAN",
                                "东校区暴雨防汛应急预案",
                                "2026.1",
                                "ART-1",
                                "第1章 > 第1条 预警颜色与事件定级分离",
                                "气象部门或校内发布的暴雨黄色、橙色预警颜色仅用于前期风险提示与定向通知，不能直接替代校园安全事件的风险等级。值班管理员须结合现场积水深度、受影响教学与通行范围核实后人工定级。"),
                        candidate(
                                art2Clause,
                                "FLOOD-EAST-PLAN",
                                "东校区暴雨防汛应急预案",
                                "2026.1",
                                "ART-2",
                                "第2章 > 第2条 东门地下通道积水警戒与抽排",
                                "当东门地下通道出现明显积水并影响通行时，值班管理员定级后应至少安排两项必办协同任务：一是设置警戒线与绕行北门标识；二是调派移动抽水泵清淤抽排。"));

        QaSynthesisOutput rainOut =
                adapter.synthesize(
                        new QaSynthesisInput(
                                "东校区东门地下通道暴雨积水该如何处置？暴雨预警颜色能直接作为事件风险等级吗？",
                                Map.of(),
                                rainCandidates,
                                List.of(EAST),
                                true));
        Set<UUID> rainCited =
                rainOut.claims().stream()
                        .flatMap(c -> c.citations().stream())
                        .map(c -> c.clauseVersionId())
                        .collect(Collectors.toSet());
        log.info(
                "[llm-eval][R雨] status={}, claims={}, citedIds={}, answer={}",
                rainOut.status(),
                rainOut.claims().size(),
                rainCited,
                rainOut.answerText());
        assertThat(rainOut.status()).isEqualTo(QaAnswerStatus.ANSWERED);
        assertThat(rainCited).containsAnyOf(art1Clause, art2Clause);

        // R火-1: Unclear location -> NEEDS_CLARIFICATION
        QaSynthesisOutput fireUnclear =
                adapter.synthesize(
                        new QaSynthesisInput(
                                "校内教学楼闻到烟味但地点不明、不知道哪栋楼和楼层，现在应立即按什么方案处置？",
                                Map.of(),
                                List.of(),
                                List.of(EAST),
                                true));
        log.info(
                "[llm-eval][R火-地点不明] status={}, missingFacts={}",
                fireUnclear.status(),
                fireUnclear.missingFacts());
        assertThat(fireUnclear.status()).isEqualTo(QaAnswerStatus.NEEDS_CLARIFICATION);

        // R火-2: No applicable clause -> INSUFFICIENT_EVIDENCE
        QaSynthesisOutput fireGap =
                adapter.synthesize(
                        new QaSynthesisInput(
                                "校园无人机航拍审批流程和禁止飞行区域如何规定？",
                                Map.of(),
                                List.of(),
                                List.of(EAST),
                                true));
        log.info("[llm-eval][R火-无依据] status={}, answer={}", fireGap.status(), fireGap.answerText());
        assertThat(fireGap.status()).isEqualTo(QaAnswerStatus.INSUFFICIENT_EVIDENCE);

        // R火-3: Two conflicting active clauses -> CONFLICT
        UUID sideA = UUID.randomUUID();
        UUID sideB = UUID.randomUUID();
        QaSynthesisOutput fireConflict =
                adapter.synthesize(
                        new QaSynthesisInput(
                                "东校区教学实验楼闻到焦糊味但尚未确认明火，是否应立即切断楼宇总电源？",
                                Map.of(),
                                List.of(
                                        candidate(
                                                sideA,
                                                "FIRE-GENERAL-PLAN",
                                                "教学楼通用消防应急预案",
                                                "2026.1",
                                                "ART-2",
                                                "第2章 > 第2条 立即切断电源",
                                                "教学楼发现疑似火情或持续焦糊味时，现场人员应立即切断楼宇总电源并启动疏散广播。"),
                                        candidate(
                                                sideB,
                                                "FIRE-LAB-SUPPLEMENT",
                                                "东校区教学实验楼消防补充规定",
                                                "2026.1",
                                                "ART-1",
                                                "第1章 > 第1条 禁止未核实擅自断电",
                                                "东校区教学实验楼尚未确认明火前，禁止擅自切断楼宇总电源，须先派微型消防站与设备管理员核实回路后再分级断电。")),
                                List.of(EAST),
                                true));
        log.info(
                "[llm-eval][R火-条款冲突] status={}, conflictSummary={}, claims={}",
                fireConflict.status(),
                fireConflict.conflictSummary(),
                fireConflict.claims().size());
        assertThat(fireConflict.status()).isEqualTo(QaAnswerStatus.CONFLICT);
    }

    private static RetrievedClauseCandidate candidate(
            UUID clauseVersionId,
            String sourceCode,
            String sourceTitle,
            String edition,
            String clauseKey,
            String locator,
            String content) {
        return new RetrievedClauseCandidate(
                UUID.randomUUID(),
                clauseVersionId,
                UUID.randomUUID(),
                clauseKey,
                UUID.randomUUID(),
                edition,
                UUID.randomUUID(),
                sourceCode,
                sourceTitle,
                "校园安全保卫处",
                locator,
                locator,
                content,
                0,
                content.length(),
                0.9);
    }
}
