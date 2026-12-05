package com.campuswatch.module.knowledge.service;

import com.campuswatch.module.identity.service.CampusSnapshot;
import com.campuswatch.module.knowledge.config.KnowledgeProperties;
import com.campuswatch.module.knowledge.controller.vo.QaConflictGroupVO;
import com.campuswatch.module.knowledge.controller.vo.QaMissingFactVO;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Deterministic offline grounded QA synthesizer for CI, unit tests, and local development without
 * external LLM API keys. Enforces strict citation grounding, missing-fact clarification, evidence
 * gap reporting, and active-clause conflict detection.
 */
@Component
@ConditionalOnProperty(
        prefix = "campuswatch.knowledge",
        name = "qa-mode",
        havingValue = "deterministic",
        matchIfMissing = true)
public class DeterministicQaSynthesisAdapter implements QaSynthesisPort {

    private static final Set<String> STOP_BIGRAMS =
            Set.of(
                    "怎么", "如何", "请问", "是否", "可以", "应该", "需要", "什么", "我们", "现在",
                    "目前", "这个", "那个", "校园", "学校", "处置", "处理", "规定", "条款", "预案",
                    "依据", "问题", "情况", "时候", "如果", "发现", "出现", "发生", "进行", "开展",
                    "相关", "有关", "适用", "现行", "有效", "怎样", "哪些", "哪条");

    private static final List<String> UNKNOWN_LOCATION_MARKERS =
            List.of(
                    "地点不明",
                    "位置不明",
                    "不知具体位置",
                    "不知道具体位置",
                    "不知道哪栋",
                    "不清楚哪栋",
                    "不确定哪栋",
                    "具体楼栋不明",
                    "楼层不明",
                    "哪栋楼不清楚",
                    "未说明地点",
                    "未知地点",
                    "地点未知",
                    "楼宇不明");

    private static final List<String> HAZARD_KEYWORDS =
            List.of("烟味", "焦糊", "火情", "着火", "明火", "积水", "漏水", "险情", "异味", "冒烟");

    private static final List<String> AFFIRMATIVE_DIRECTIVES =
            List.of(
                    "立即切断",
                    "立即断电",
                    "直接断电",
                    "立即拉闸",
                    "必须立即",
                    "立即撤离",
                    "立即疏散",
                    "强制疏散",
                    "直接按",
                    "自动按",
                    "直接套用",
                    "立即封闭",
                    "无需核实",
                    "直接执行");

    private static final List<String> PROHIBITIVE_DIRECTIVES =
            List.of(
                    "禁止擅自",
                    "不得擅自",
                    "严禁擅自",
                    "禁止直接",
                    "不得直接",
                    "严禁直接",
                    "禁止立即",
                    "切勿直接",
                    "暂缓",
                    "不能直接",
                    "原地等待",
                    "禁止撤离",
                    "不得撤离",
                    "未确认明火前禁止",
                    "尚未确认明火前禁止");

    private final KnowledgeProperties properties;

    @Autowired
    public DeterministicQaSynthesisAdapter(KnowledgeProperties properties) {
        this.properties = properties;
    }

    @Override
    public QaSynthesisOutput synthesize(QaSynthesisInput input) {
        String question = input.question() == null ? "" : input.question().trim();
        Map<String, String> facts = input.supplementFacts() == null ? Map.of() : input.supplementFacts();
        String combinedQuery = buildCombinedQuery(question, facts);

        int promptTokens = estimateTokens(QaPromptTemplate.userPrompt(input));

        // 1. Check if critical field-location fact is explicitly missing in a hazard query
        if (needsLocationClarification(question, facts)) {
            QaMissingFactVO locationMissing =
                    new QaMissingFactVO(
                            "location",
                            "具体楼宇与楼层",
                            "请补充现场涉及的具体楼宇名称、楼层或房间位置，以便核实适用预案条款。",
                            true);
            String text =
                    "当前缺少影响现场判断的必要事实，系统暂不编造处置结论，请先补充：\n"
                            + "- "
                            + locationMissing.label()
                            + "："
                            + locationMissing.prompt();
            return new QaSynthesisOutput(
                    QaAnswerStatus.NEEDS_CLARIFICATION,
                    text,
                    List.of(),
                    List.of(locationMissing),
                    null,
                    List.of(),
                    properties.getQaModelName(),
                    properties.getQaPromptVersion(),
                    promptTokens,
                    estimateTokens(text));
        }

        // 2. Filter retrieved active candidates by vector score + lexical domain grounding
        List<RetrievedClauseCandidate> candidates =
                input.candidates() == null ? List.of() : input.candidates();
        Set<String> queryTerms = extractDomainTerms(combinedQuery);
        List<ScoredCandidate> relevant = rankRelevantCandidates(candidates, queryTerms);

        if (relevant.isEmpty()) {
            String scopeDesc = describeScope(input.scopeCampuses());
            String text =
                    "在"
                            + scopeDesc
                            + "当前已审核且在有效期内的公开预案与制度中，未检索到可直接支持该问题的适用条款。"
                            + "为避免误导，系统不编造处置结论；建议核对所选校区、补充更具体的现场信息，或联系值班管理员人工研判。";
            return new QaSynthesisOutput(
                    QaAnswerStatus.INSUFFICIENT_EVIDENCE,
                    text,
                    List.of(),
                    List.of(),
                    null,
                    List.of(),
                    properties.getQaModelName(),
                    properties.getQaPromptVersion(),
                    promptTokens,
                    estimateTokens(text));
        }

        // 3. Detect conflicting directives among relevant active clauses
        ConflictPair conflict = detectConflict(relevant);
        if (conflict != null) {
            return buildConflictOutput(conflict, input.scopeCampuses(), promptTokens);
        }

        // 4. Build grounded claims with item-by-item citations from top relevant candidates
        List<ScoredCandidate> selected = selectClaimsCandidates(relevant, queryTerms);
        List<SynthesizedClaim> claims = new ArrayList<>();
        StringBuilder answerBuilder = new StringBuilder();

        for (int i = 0; i < selected.size(); i++) {
            int claimNo = i + 1;
            RetrievedClauseCandidate c = selected.get(i).candidate();
            String statement = buildGroundedStatement(c);
            SynthesizedCitation citation =
                    new SynthesizedCitation(
                            c.chunkId(),
                            c.clauseVersionId(),
                            c.startOffset(),
                            c.endOffset(),
                            c.chunkContent(),
                            null);
            claims.add(
                    new SynthesizedClaim(
                            claimNo, statement, true, "SUPPORTED", List.of(citation)));
            if (i > 0) {
                answerBuilder.append("\n");
            }
            answerBuilder
                    .append(claimNo)
                    .append(". ")
                    .append(statement)
                    .append("（依据：《")
                    .append(c.sourceTitle())
                    .append("》v")
                    .append(c.edition())
                    .append(" · ")
                    .append(c.locator())
                    .append("）");
        }

        String answerText = answerBuilder.toString();
        return new QaSynthesisOutput(
                QaAnswerStatus.ANSWERED,
                answerText,
                claims,
                List.of(),
                null,
                List.of(),
                properties.getQaModelName(),
                properties.getQaPromptVersion(),
                promptTokens,
                estimateTokens(answerText));
    }

    private boolean needsLocationClarification(String question, Map<String, String> facts) {
        if (hasFact(facts, "location") || hasFact(facts, "building") || hasFact(facts, "floor")) {
            return false;
        }
        boolean mentionsUnknownLocation =
                UNKNOWN_LOCATION_MARKERS.stream().anyMatch(question::contains);
        if (mentionsUnknownLocation) {
            return true;
        }
        boolean mentionsHazard = HAZARD_KEYWORDS.stream().anyMatch(question::contains);
        boolean mentionsUnclearPlace =
                question.contains("不知道在") || question.contains("不清楚在") || question.contains("哪一栋");
        return mentionsHazard && mentionsUnclearPlace;
    }

    private static boolean hasFact(Map<String, String> facts, String key) {
        String val = facts.get(key);
        return val != null && !val.isBlank();
    }

    private List<ScoredCandidate> rankRelevantCandidates(
            List<RetrievedClauseCandidate> candidates, Set<String> queryTerms) {
        double minScore = Math.max(0.0, properties.getQaMinScore());
        List<ScoredCandidate> scored = new ArrayList<>();
        for (RetrievedClauseCandidate candidate : candidates) {
            String haystack =
                    candidate.sourceTitle()
                            + " "
                            + candidate.locator()
                            + " "
                            + candidate.clauseTitle()
                            + " "
                            + candidate.chunkContent();
            Set<String> candidateTerms = extractDomainTerms(haystack);
            int overlap = countOverlap(queryTerms, candidateTerms);
            boolean highVectorScore = candidate.score() >= 0.45;
            boolean passesFloor =
                    candidate.score() >= minScore
                            && (overlap >= 2 || highVectorScore || (queryTerms.isEmpty() && candidate.score() >= minScore));
            // Also allow strong lexical match even when hash embedding cosine is slightly lower
            boolean strongLexical = overlap >= 4 && candidate.score() >= 0.05;
            if (passesFloor || strongLexical) {
                double combined = candidate.score() + Math.min(0.60, overlap * 0.045);
                scored.add(new ScoredCandidate(candidate, overlap, combined, candidateTerms));
            }
        }
        scored.sort(
                Comparator.comparingDouble(ScoredCandidate::combinedScore)
                        .reversed()
                        .thenComparing(sc -> sc.candidate().clauseVersionId()));
        return scored;
    }

    private static List<ScoredCandidate> selectClaimsCandidates(
            List<ScoredCandidate> relevant, Set<String> queryTerms) {
        if (relevant.size() <= 1) {
            return relevant;
        }
        List<ScoredCandidate> selected = new ArrayList<>();
        Set<String> coveredTerms = new LinkedHashSet<>();
        double topScore = relevant.get(0).combinedScore();
        selected.add(relevant.get(0));
        for (String t : relevant.get(0).terms()) {
            if (queryTerms.contains(t)) {
                coveredTerms.add(t);
            }
        }

        for (int i = 1; i < relevant.size() && selected.size() < 3; i++) {
            ScoredCandidate sc = relevant.get(i);
            long newMatches =
                    sc.terms().stream()
                            .filter(queryTerms::contains)
                            .filter(t -> !coveredTerms.contains(t))
                            .count();
            boolean competitiveScore = sc.combinedScore() >= topScore * 0.55;
            if (competitiveScore || newMatches >= 2) {
                selected.add(sc);
                sc.terms().stream().filter(queryTerms::contains).forEach(coveredTerms::add);
            }
        }
        return selected;
    }

    private ConflictPair detectConflict(List<ScoredCandidate> relevant) {
        int limit = Math.min(relevant.size(), 6);
        for (int i = 0; i < limit; i++) {
            for (int j = i + 1; j < limit; j++) {
                ScoredCandidate a = relevant.get(i);
                ScoredCandidate b = relevant.get(j);
                if (a.candidate().clauseVersionId().equals(b.candidate().clauseVersionId())) {
                    continue;
                }
                String topic = findConflictTopic(a, b);
                if (topic != null) {
                    // Order SIDE_A as affirmative/immediate, SIDE_B as prohibitive/deferral when possible
                    boolean aProhibitive = containsAny(a.candidate().chunkContent(), PROHIBITIVE_DIRECTIVES);
                    boolean bProhibitive = containsAny(b.candidate().chunkContent(), PROHIBITIVE_DIRECTIVES);
                    if (aProhibitive && !bProhibitive) {
                        return new ConflictPair(topic, b.candidate(), a.candidate());
                    }
                    return new ConflictPair(topic, a.candidate(), b.candidate());
                }
            }
        }
        return null;
    }

    private static String findConflictTopic(ScoredCandidate a, ScoredCandidate b) {
        String textA = a.candidate().clauseTitle() + " " + a.candidate().chunkContent();
        String textB = b.candidate().clauseTitle() + " " + b.candidate().chunkContent();

        boolean aAff = containsAny(textA, AFFIRMATIVE_DIRECTIVES);
        boolean bAff = containsAny(textB, AFFIRMATIVE_DIRECTIVES);
        boolean aProh = containsAny(textA, PROHIBITIVE_DIRECTIVES);
        boolean bProh = containsAny(textB, PROHIBITIVE_DIRECTIVES);

        boolean oppositePolarity = (aAff && bProh) || (bAff && aProh);
        if (!oppositePolarity) {
            return null;
        }

        // Domain-specific high-confidence conflict topics
        if (bothContainAny(textA, textB, List.of("电源", "断电", "拉闸"))) {
            return "疑似火情处置中是否立即切断楼宇电源";
        }
        if (bothContainAny(textA, textB, List.of("疏散", "撤离"))) {
            return "现场人员是否应立即组织疏散撤离";
        }
        if (bothContainAny(textA, textB, List.of("预警颜色", "风险等级", "定级"))) {
            return "预警颜色与校园事件风险定级的适用口径";
        }
        if (bothContainAny(textA, textB, List.of("封闭", "封控", "通道"))) {
            return "积水或险情区域的封闭封控执行口径";
        }

        // General opposing directives across two distinct sources sharing >=3 domain terms
        if (!a.candidate().sourceId().equals(b.candidate().sourceId())) {
            int shared = countOverlap(a.terms(), b.terms());
            if (shared >= 3) {
                return "现行有效条款存在相互冲突的执行要求";
            }
        }
        return null;
    }

    private QaSynthesisOutput buildConflictOutput(
            ConflictPair conflict, List<CampusSnapshot> scopeCampuses, int promptTokens) {
        RetrievedClauseCandidate sideA = conflict.sideA();
        RetrievedClauseCandidate sideB = conflict.sideB();

        String sideALabel = sideA.sourceTitle() + "（v" + sideA.edition() + "）";
        String sideBLabel = sideB.sourceTitle() + "（v" + sideB.edition() + "）";

        String conflictSummary =
                "在"
                        + describeScope(scopeCampuses)
                        + "现行有效制度中，针对「"
                        + conflict.topic()
                        + "」检索到两份相互冲突的有效条款："
                        + sideALabel
                        + " 与 "
                        + sideBLabel
                        + "。";

        SynthesizedCitation citA =
                new SynthesizedCitation(
                        sideA.chunkId(),
                        sideA.clauseVersionId(),
                        sideA.startOffset(),
                        sideA.endOffset(),
                        sideA.chunkContent(),
                        "SIDE_A");
        SynthesizedCitation citB =
                new SynthesizedCitation(
                        sideB.chunkId(),
                        sideB.clauseVersionId(),
                        sideB.startOffset(),
                        sideB.endOffset(),
                        sideB.chunkContent(),
                        "SIDE_B");

        String stmtA =
                "来源 A（" + sideALabel + " · " + sideA.locator() + "）：" + buildGroundedStatement(sideA);
        String stmtB =
                "来源 B（" + sideBLabel + " · " + sideB.locator() + "）：" + buildGroundedStatement(sideB);

        List<SynthesizedClaim> claims =
                List.of(
                        new SynthesizedClaim(1, stmtA, true, "CONFLICTING", List.of(citA)),
                        new SynthesizedClaim(2, stmtB, true, "CONFLICTING", List.of(citB)));

        QaConflictGroupVO group =
                new QaConflictGroupVO(
                        conflict.topic(),
                        sideALabel,
                        sideBLabel,
                        List.of(sideA.clauseVersionId(), sideB.clauseVersionId()));

        String answerText =
                conflictSummary
                        + "\n系统已并列展示冲突来源条款，不擅自替人工择一执行，请值班管理员结合现场实际情况审阅并登记采信理由：\n"
                        + "1. "
                        + stmtA
                        + "\n2. "
                        + stmtB;

        return new QaSynthesisOutput(
                QaAnswerStatus.CONFLICT,
                answerText,
                claims,
                List.of(),
                conflictSummary,
                List.of(group),
                properties.getQaModelName(),
                properties.getQaPromptVersion(),
                promptTokens,
                estimateTokens(answerText));
    }

    private static String buildGroundedStatement(RetrievedClauseCandidate candidate) {
        String content = candidate.chunkContent().trim().replaceAll("\\s+", " ");
        if (content.length() > 260) {
            return content.substring(0, 257) + "...";
        }
        return content;
    }

    private static String describeScope(List<CampusSnapshot> scopeCampuses) {
        if (scopeCampuses == null || scopeCampuses.isEmpty()) {
            return "当前范围";
        }
        return scopeCampuses.stream().map(CampusSnapshot::name).collect(Collectors.joining("、"));
    }

    private static String buildCombinedQuery(String question, Map<String, String> facts) {
        if (facts.isEmpty()) {
            return question;
        }
        StringBuilder sb = new StringBuilder(question);
        for (Map.Entry<String, String> entry : facts.entrySet()) {
            if (entry.getValue() != null && !entry.getValue().isBlank()) {
                sb.append(' ').append(entry.getValue().trim());
            }
        }
        return sb.toString();
    }

    private static boolean containsAny(String text, List<String> markers) {
        for (String m : markers) {
            if (text.contains(m)) {
                return true;
            }
        }
        return false;
    }

    private static boolean bothContainAny(String textA, String textB, List<String> keywords) {
        boolean a = containsAny(textA, keywords);
        boolean b = containsAny(textB, keywords);
        return a && b;
    }

    static Set<String> extractDomainTerms(String text) {
        Set<String> terms = new LinkedHashSet<>();
        if (text == null || text.isBlank()) {
            return terms;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        StringBuilder asciiToken = new StringBuilder();
        StringBuilder hanRun = new StringBuilder();

        for (int i = 0; i < lower.length(); i++) {
            char ch = lower.charAt(i);
            if (Character.UnicodeScript.of(ch) == Character.UnicodeScript.HAN) {
                flushAscii(asciiToken, terms);
                hanRun.append(ch);
            } else if (Character.isLetterOrDigit(ch)) {
                flushHan(hanRun, terms);
                asciiToken.append(ch);
            } else {
                flushAscii(asciiToken, terms);
                flushHan(hanRun, terms);
            }
        }
        flushAscii(asciiToken, terms);
        flushHan(hanRun, terms);
        return terms;
    }

    private static void flushAscii(StringBuilder token, Set<String> out) {
        if (token.length() >= 2) {
            out.add(token.toString());
        }
        token.setLength(0);
    }

    private static void flushHan(StringBuilder run, Set<String> out) {
        if (run.length() >= 2) {
            String s = run.toString();
            for (int i = 0; i + 1 < s.length(); i++) {
                String bigram = s.substring(i, i + 2);
                if (!STOP_BIGRAMS.contains(bigram)) {
                    out.add(bigram);
                }
            }
        }
        run.setLength(0);
    }

    private static int countOverlap(Set<String> a, Set<String> b) {
        int count = 0;
        for (String term : a) {
            if (b.contains(term)) {
                count++;
            }
        }
        return count;
    }

    private static int estimateTokens(String text) {
        if (text == null || text.isBlank()) {
            return 0;
        }
        return Math.max(1, (int) Math.ceil(text.length() / 1.8));
    }

    private record ScoredCandidate(
            RetrievedClauseCandidate candidate,
            int lexicalOverlap,
            double combinedScore,
            Set<String> terms) {}

    private record ConflictPair(
            String topic, RetrievedClauseCandidate sideA, RetrievedClauseCandidate sideB) {}
}
