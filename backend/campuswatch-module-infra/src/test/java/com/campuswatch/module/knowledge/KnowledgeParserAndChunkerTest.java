package com.campuswatch.module.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.campuswatch.module.knowledge.service.DeterministicClauseChunker;
import com.campuswatch.module.knowledge.service.DeterministicClauseChunker.ClauseChunk;
import com.campuswatch.module.knowledge.service.DeterministicHashEmbeddingAdapter;
import com.campuswatch.module.knowledge.service.KnowledgeDocumentParser;
import com.campuswatch.module.knowledge.service.KnowledgeDocumentParser.ParsedClause;
import com.campuswatch.module.knowledge.service.KnowledgeFailureStep;
import com.campuswatch.module.knowledge.service.KnowledgePipelineException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class KnowledgeParserAndChunkerTest {

    private final KnowledgeDocumentParser parser = new KnowledgeDocumentParser();
    private final DeterministicClauseChunker chunker = new DeterministicClauseChunker(120, 20);
    private final DeterministicHashEmbeddingAdapter embedder =
            new DeterministicHashEmbeddingAdapter(1536);

    @Test
    void parsesMarkdownChaptersAndChineseArticlesWithStableKeysAndLocators() {
        String markdown =
                """
                # 第1章 预警响应
                ## 第1条 预警颜色与事件定级分离
                气象预警颜色仅作风险提示，事件风险等级由管理员核实后人工定级。

                # 第2章 现场处置
                ## 第2条 东门地下通道积水警戒与抽排
                东门地下通道出现积水漫过排水沟时，应安排警戒封控与移动泵抽排两项协同任务。
                """;

        List<ParsedClause> clauses =
                parser.parse("text/markdown", markdown.getBytes(StandardCharsets.UTF_8));

        assertThat(clauses).hasSize(2);
        assertThat(clauses.get(0).clauseKey()).isEqualTo("ART-1");
        assertThat(clauses.get(0).locator()).isEqualTo("第1章 预警响应 > 第1条 预警颜色与事件定级分离");
        assertThat(clauses.get(1).clauseKey()).isEqualTo("ART-2");
        assertThat(clauses.get(1).locator()).isEqualTo("第2章 现场处置 > 第2条 东门地下通道积水警戒与抽排");
    }

    @Test
    void failsWithParseDocumentStepWhenPdfContainsNoExtractableText() {
        byte[] scannedPdf = "%PDF-1.7\n1 0 obj << /Type /Catalog >> endobj\n%%EOF"
                .getBytes(StandardCharsets.US_ASCII);

        assertThatThrownBy(() -> parser.parse("application/pdf", scannedPdf))
                .isInstanceOf(KnowledgePipelineException.class)
                .satisfies(
                        ex ->
                                assertThat(((KnowledgePipelineException) ex).getStep())
                                        .isEqualTo(KnowledgeFailureStep.PARSE_DOCUMENT));
    }

    @Test
    void producesDeterministicChunkIdsAndAccurateOffsetsOnRetry() {
        UUID versionId = UUID.fromString("55555555-5555-4555-8555-000000000001");
        String longClause =
                "东门地下通道积水警戒与抽排处置规程：".repeat(12) + "确保师生绕行北门并持续监测水位变化。";

        List<ClauseChunk> first = chunker.chunk(versionId, "ART-2", longClause);
        List<ClauseChunk> second = chunker.chunk(versionId, "ART-2", longClause);

        assertThat(first.size()).isGreaterThan(1);
        assertThat(first).isEqualTo(second);
        for (ClauseChunk chunk : first) {
            assertThat(longClause.substring(chunk.startOffset(), chunk.endOffset()))
                    .isEqualTo(chunk.content());
        }
    }

    @Test
    void deterministicHashEmbeddingRanksMatchingDomainHigher() {
        float[] rainQuery = embedder.embed("东门地下通道暴雨积水警戒与抽排");
        float[] rainClause = embedder.embed("东门地下通道出现暴雨积水时应设置警戒线并调派抽水泵抽排");
        float[] fireClause = embedder.embed("教学楼发生明火或烟雾时应启动楼层疏散并通知微型消防站");

        assertThat(rainQuery).hasSize(1536);
        assertThat(cosine(rainQuery, rainClause)).isGreaterThan(cosine(rainQuery, fireClause));
    }

    private static double cosine(float[] a, float[] b) {
        double dot = 0;
        for (int i = 0; i < a.length; i++) {
            dot += (double) a[i] * (double) b[i];
        }
        return dot;
    }
}
