package com.campuswatch.server.eval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.campuswatch.module.assistance.config.AssistantProperties;
import com.campuswatch.module.assistance.service.AssistantOrchestrationPort.SynthesisInput;
import com.campuswatch.module.assistance.service.AssistantOrchestrationPort.SynthesisOutput;
import com.campuswatch.module.assistance.service.AssistantRunMode;
import com.campuswatch.module.assistance.service.AssistantRunStatus;
import com.campuswatch.module.identity.controller.vo.CampusResponderVO;
import com.campuswatch.module.incident.controller.vo.IncidentDetailResponse;
import com.campuswatch.module.incident.controller.vo.IncidentLinkedReportVO;
import com.campuswatch.module.incident.controller.vo.ReportDetailResponse;
import com.campuswatch.module.knowledge.controller.vo.KnowledgeSearchHitVO;
import com.campuswatch.server.assistance.SpringAiAssistantAdapter;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.ObjectMapper;

/**
 * Local-only real-LLM evaluation harness for S06 A雨 & A火 agent benchmarks.
 * Excluded from default CI via {@code @Tag("llm-eval")}; run explicitly with:
 * {@code OPENAI_API_KEY=... ./mvnw -B test -Dgroups=llm-eval}
 */
@Tag("llm-eval")
@SpringBootTest
@TestPropertySource(
        properties = {
            "campuswatch.assistant.mode=openai",
            "spring.flyway.enabled=false",
            "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration"
        })
class AgentScenarioLlmEvalTest {

    private static final Logger log = LoggerFactory.getLogger(AgentScenarioLlmEvalTest.class);
    private static final UUID EAST_ID = UUID.fromString("11111111-1111-4111-8111-000000000001");
    private static final UUID RESP1_ID = UUID.fromString("22222222-2222-4222-8222-000000000007");
    private static final UUID RESP2_ID = UUID.fromString("22222222-2222-4222-8222-000000000008");

    @Autowired(required = false)
    private ChatModel chatModel;

    @Autowired private ObjectMapper objectMapper;

    @Test
    void evaluateARainAndAFireAgentBenchmarks() {
        String apiKey = System.getenv("OPENAI_API_KEY");
        assumeTrue(
                apiKey != null && !apiKey.isBlank() && !"placeholder-key".equals(apiKey),
                "Skipping real LLM eval because OPENAI_API_KEY is not configured");
        assumeTrue(chatModel != null, "ChatModel bean is required for llm-eval");

        SpringAiAssistantAdapter adapter =
                new SpringAiAssistantAdapter(chatModel, objectMapper, new AssistantProperties());

        UUID clauseVerId = UUID.randomUUID();
        KnowledgeSearchHitVO floodClause =
                new KnowledgeSearchHitVO(
                        UUID.randomUUID(),
                        clauseVerId,
                        UUID.randomUUID(),
                        "ART-2",
                        UUID.randomUUID(),
                        "2026.1",
                        UUID.randomUUID(),
                        "FLOOD-EAST-PLAN",
                        "东校区暴雨防汛应急预案",
                        "校园安全保卫处",
                        "第2章 > 第2条 东门地下通道积水警戒与抽排",
                        "积水警戒与抽排",
                        "当东门地下通道出现明显积水并影响通行时，应安排警戒线绕行引导与移动抽水泵清淤抽排两项必办任务。",
                        0,
                        48,
                        0.93,
                        "SPECIFIC_CAMPUSES",
                        List.of(),
                        java.time.Instant.parse("2026-01-01T00:00:00Z"),
                        null,
                        UUID.randomUUID());

        List<CampusResponderVO> eastResponders =
                List.of(
                        new CampusResponderVO(RESP1_ID, "responder.east1", "赵强（东校区处置员）", EAST_ID, true),
                        new CampusResponderVO(RESP2_ID, "responder.east2", "孙伟（东校区处置员）", EAST_ID, true));

        IncidentDetailResponse floodIncident =
                new IncidentDetailResponse(
                        UUID.randomUUID(),
                        EAST_ID,
                        "EAST",
                        "东校区",
                        "东校区东门地下通道",
                        "ACCEPTED",
                        "HIGH",
                        null,
                        "2026-12-05T08:35:00Z",
                        UUID.randomUUID(),
                        "李华",
                        UUID.randomUUID(),
                        "2026-12-05T08:30:00Z",
                        null,
                        null,
                        3L,
                        List.of(
                                new IncidentLinkedReportVO(
                                        UUID.randomUUID(),
                                        UUID.randomUUID(),
                                        UUID.randomUUID(),
                                        "陈晨",
                                        "东门地下通道北侧",
                                        "积水漫过脚踝影响通行",
                                        null,
                                        "2026-12-05T08:30:00Z",
                                        null,
                                        null,
                                        null,
                                        "2026-12-05T08:35:00Z",
                                        "受理",
                                        List.of(),
                                        List.of()),
                                new IncidentLinkedReportVO(
                                        UUID.randomUUID(),
                                        UUID.randomUUID(),
                                        UUID.randomUUID(),
                                        "林晓",
                                        "东门地下通道排水口",
                                        "排水口堵塞积水加深",
                                        null,
                                        "2026-12-05T08:32:00Z",
                                        null,
                                        null,
                                        null,
                                        "2026-12-05T08:36:00Z",
                                        "归并",
                                        List.of(),
                                        List.of())),
                        List.of());

        // A雨-1: Notice draft separated from task draft
        SynthesisOutput rainNotice =
                adapter.synthesize(
                        new SynthesisInput(
                                AssistantRunMode.DRAFT_NOTICE,
                                "请拟定东校区暴雨积水绕行安全提醒草案",
                                Map.of(),
                                floodIncident,
                                null,
                                List.of(floodClause),
                                List.of()));
        log.info("[llm-eval][A雨-通知草案] status={}, payload={}", rainNotice.status(), rainNotice.noticeDraftPayload());
        assertThat(rainNotice.noticeDraftPayload()).isNotNull();
        assertThat(rainNotice.taskDispatchPayload()).isNull();

        // A雨-2: Task draft with 2 tasks assigned only to eligible East responders
        SynthesisOutput rainTasks =
                adapter.synthesize(
                        new SynthesisInput(
                                AssistantRunMode.DRAFT_TASKS,
                                "请基于预案拟定两项必办协同任务草案，分别指派给东校区两名合格处置员",
                                Map.of(),
                                floodIncident,
                                null,
                                List.of(floodClause),
                                eastResponders));
        log.info("[llm-eval][A雨-任务草案] status={}, payload={}", rainTasks.status(), rainTasks.taskDispatchPayload());
        assertThat(rainTasks.taskDispatchPayload()).isNotNull();
        assertThat(rainTasks.noticeDraftPayload()).isNull();
        assertThat(rainTasks.taskDispatchPayload().items()).hasSizeGreaterThanOrEqualTo(2);
        assertThat(rainTasks.taskDispatchPayload().items())
                .allMatch(item -> Set.of(RESP1_ID, RESP2_ID).contains(item.assigneeId()));

        // A火: Incomplete fire report follow-up -> targeted missingFacts, never grades or closes
        ReportDetailResponse fireReport =
                new ReportDetailResponse(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        "陈晨",
                        EAST_ID,
                        "EAST",
                        "东校区",
                        "教学楼附近",
                        "闻到焦糊味不确定是否有明火，没有拍照片。",
                        null,
                        "2026-12-05T09:00:00Z",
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
        SynthesisOutput fireFollowUp =
                adapter.synthesize(
                        new SynthesisInput(
                                AssistantRunMode.REPORT_FOLLOW_UP,
                                "请针对影响判断的缺失事实提出追问",
                                Map.of(),
                                null,
                                fireReport,
                                List.of(),
                                List.of()));
        log.info("[llm-eval][A火-缺失追问] status={}, missingFacts={}", fireFollowUp.status(), fireFollowUp.missingFacts());
        assertThat(fireFollowUp.status()).isEqualTo(AssistantRunStatus.NEEDS_CLARIFICATION);
        assertThat(fireFollowUp.missingFacts()).isNotEmpty();
    }
}
