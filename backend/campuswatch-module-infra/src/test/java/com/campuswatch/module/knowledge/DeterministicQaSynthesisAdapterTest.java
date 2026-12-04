package com.campuswatch.module.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import com.campuswatch.module.identity.service.CampusSnapshot;
import com.campuswatch.module.knowledge.config.KnowledgeProperties;
import com.campuswatch.module.knowledge.service.DeterministicQaSynthesisAdapter;
import com.campuswatch.module.knowledge.service.QaAnswerStatus;
import com.campuswatch.module.knowledge.service.QaSynthesisPort.QaSynthesisInput;
import com.campuswatch.module.knowledge.service.QaSynthesisPort.QaSynthesisOutput;
import com.campuswatch.module.knowledge.service.QaSynthesisPort.RetrievedClauseCandidate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DeterministicQaSynthesisAdapterTest {

    private static final UUID EAST_ID = UUID.fromString("11111111-1111-4111-8111-000000000001");
    private static final CampusSnapshot EAST =
            new CampusSnapshot(EAST_ID, "EAST", "东校区", "Asia/Shanghai", 1L);

    private final DeterministicQaSynthesisAdapter adapter =
            new DeterministicQaSynthesisAdapter(new KnowledgeProperties());

    @Test
    void answersRainScenarioWithItemByItemCitationsAndWarningColorSeparation() {
        RetrievedClauseCandidate art1 =
                candidate(
                        "FLOOD-EAST-PLAN",
                        "东校区暴雨防汛应急预案",
                        "2026.1",
                        "ART-1",
                        "第1章 预警与定级原则 > 第1条 预警颜色与事件定级分离",
                        "第1条 预警颜色与事件定级分离",
                        "气象部门或校内发布的暴雨黄色、橙色预警颜色仅用于前期风险提示与定向通知，不能直接替代校园安全事件的风险等级。值班管理员须结合现场积水深度、受影响教学与通行范围核实后人工定级。",
                        0.82);
        RetrievedClauseCandidate art2 =
                candidate(
                        "FLOOD-EAST-PLAN",
                        "东校区暴雨防汛应急预案",
                        "2026.1",
                        "ART-2",
                        "第2章 东门低洼区域现场处置 > 第2条 东门地下通道积水警戒与抽排",
                        "第2条 东门地下通道积水警戒与抽排",
                        "当东门地下通道或周边低洼路段出现明显积水并影响通行时，值班管理员定级后应至少安排两项必办协同任务：一是在积水两端设置警戒线与绕行北门引导标识；二是调派移动抽水泵清理排水口并持续抽排至恢复安全通行。",
                        0.89);

        QaSynthesisOutput output =
                adapter.synthesize(
                        new QaSynthesisInput(
                                "东门地下通道暴雨积水怎么处置？暴雨预警颜色能直接当风险等级吗？",
                                Map.of(),
                                List.of(art2, art1),
                                List.of(EAST),
                                true));

        assertThat(output.status()).isEqualTo(QaAnswerStatus.ANSWERED);
        assertThat(output.claims()).hasSize(2);
        assertThat(output.claims())
                .allSatisfy(
                        claim -> {
                            assertThat(claim.supported()).isTrue();
                            assertThat(claim.evidenceStatus()).isEqualTo("SUPPORTED");
                            assertThat(claim.citations()).isNotEmpty();
                        });
        assertThat(output.answerText()).contains("不能直接替代");
        assertThat(output.answerText()).contains("警戒线");
    }

    @Test
    void requestsClarificationWhenFireLocationIsExplicitlyUnknown() {
        QaSynthesisOutput output =
                adapter.synthesize(
                        new QaSynthesisInput(
                                "教学楼闻到焦糊烟味但地点不明，不知道哪栋楼，现在怎么处置？",
                                Map.of(),
                                List.of(),
                                List.of(EAST),
                                true));

        assertThat(output.status()).isEqualTo(QaAnswerStatus.NEEDS_CLARIFICATION);
        assertThat(output.missingFacts()).extracting(mf -> mf.field()).contains("location");
        assertThat(output.claims()).isEmpty();
    }

    @Test
    void reportsInsufficientEvidenceForUnrelatedQueryWithoutFabricatingCitations() {
        RetrievedClauseCandidate floodClause =
                candidate(
                        "FLOOD-EAST-PLAN",
                        "东校区暴雨防汛应急预案",
                        "2026.1",
                        "ART-2",
                        "第2章 > 第2条 积水抽排",
                        "第2条 积水抽排",
                        "东门地下通道出现积水时安排警戒与移动泵抽排。",
                        0.15);

        QaSynthesisOutput output =
                adapter.synthesize(
                        new QaSynthesisInput(
                                "校园无人机航拍申请需要提前几天报备审批？",
                                Map.of(),
                                List.of(floodClause),
                                List.of(EAST),
                                true));

        assertThat(output.status()).isEqualTo(QaAnswerStatus.INSUFFICIENT_EVIDENCE);
        assertThat(output.claims()).isEmpty();
        assertThat(output.answerText()).contains("不编造处置结论");
    }

    @Test
    void detectsActiveClauseConflictAndListsBothSourcesSideBySide() {
        RetrievedClauseCandidate generalFire =
                candidate(
                        "FIRE-GENERAL-PLAN",
                        "教学楼通用消防应急预案",
                        "2026.1",
                        "ART-2",
                        "第2章 断电与疏散 > 第2条 立即切断电源要求",
                        "第2条 立即切断电源要求",
                        "教学楼发现疑似火情或明显焦糊味时，现场人员应立即切断楼宇总电源并启动疏散广播，防止电气火情扩大。",
                        0.88);
        RetrievedClauseCandidate labFire =
                candidate(
                        "FIRE-LAB-SUPPLEMENT",
                        "东校区教学实验楼消防补充规定",
                        "2026.1",
                        "ART-1",
                        "第1章 断电边界 > 第1条 禁止未核实擅自拉闸",
                        "第1条 禁止未核实擅自拉闸",
                        "教学实验楼在尚未确认明火前禁止擅自切断楼宇总电源，须先派微型消防站与设备管理员核实具体回路后再分级断电。",
                        0.86);

        QaSynthesisOutput output =
                adapter.synthesize(
                        new QaSynthesisInput(
                                "东校区教学楼闻到焦糊味但还没见明火，是否应立即切断楼宇总电源？",
                                Map.of(),
                                List.of(generalFire, labFire),
                                List.of(EAST),
                                true));

        assertThat(output.status()).isEqualTo(QaAnswerStatus.CONFLICT);
        assertThat(output.conflictSummary()).contains("教学楼通用消防应急预案").contains("东校区教学实验楼消防补充规定");
        assertThat(output.conflictGroups()).hasSize(1);
        assertThat(output.claims()).hasSize(2);
        assertThat(output.claims().get(0).citations().get(0).conflictSide()).isEqualTo("SIDE_A");
        assertThat(output.claims().get(1).citations().get(0).conflictSide()).isEqualTo("SIDE_B");
    }

    private static RetrievedClauseCandidate candidate(
            String sourceCode,
            String sourceTitle,
            String edition,
            String clauseKey,
            String locator,
            String clauseTitle,
            String content,
            double score) {
        return new RetrievedClauseCandidate(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                clauseKey,
                UUID.randomUUID(),
                edition,
                UUID.randomUUID(),
                sourceCode,
                sourceTitle,
                "校园安全保卫处",
                locator,
                clauseTitle,
                content,
                0,
                content.length(),
                score);
    }
}
