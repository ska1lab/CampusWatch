package com.campuswatch.module.knowledge.service;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Deterministic parser extracting structured clauses with stable clauseKey and hierarchical locator
 * from Markdown, plain text, and simple text-based PDF documents.
 */
@Component
public class KnowledgeDocumentParser {

    private static final Pattern HEADING_PATTERN = Pattern.compile("^(#{1,4})\\s+(.+?)\\s*$");
    private static final Pattern CHINESE_ARTICLE_PATTERN =
            Pattern.compile("^第([0-9一二三四五六七八九十百千]+)条\\s*(.*)$");
    private static final Pattern PDF_TEXT_LITERAL_PATTERN =
            Pattern.compile("\\(([^()\\\\]*(?:\\\\.[^()\\\\]*)*)\\)\\s*Tj");

    public record ParsedClause(
            int order, String clauseKey, String clauseTitle, String locator, String originalText) {}

    public List<ParsedClause> parse(String mediaType, byte[] content) {
        if (content == null || content.length == 0) {
            throw new KnowledgePipelineException(
                    KnowledgeFailureStep.PARSE_DOCUMENT, "文档内容为空，无法解析条款");
        }
        String text = extractText(mediaType, content);
        if (text == null || text.isBlank()) {
            throw new KnowledgePipelineException(
                    KnowledgeFailureStep.PARSE_DOCUMENT, "未能从文档中提取到可索引的有效正文");
        }

        List<ParsedClause> clauses = parseStructuredClauses(text);
        if (clauses.isEmpty()) {
            throw new KnowledgePipelineException(
                    KnowledgeFailureStep.PARSE_DOCUMENT, "未能从文档中识别出任何有效条款段落");
        }
        return clauses;
    }

    private String extractText(String mediaType, byte[] content) {
        if ("application/pdf".equalsIgnoreCase(mediaType)) {
            return extractSimplePdfText(content);
        }
        return new String(content, StandardCharsets.UTF_8)
                .replace("\r\n", "\n")
                .replace("\r", "\n");
    }

    private String extractSimplePdfText(byte[] content) {
        String raw = new String(content, StandardCharsets.UTF_8);
        Matcher matcher = PDF_TEXT_LITERAL_PATTERN.matcher(raw);
        StringBuilder extracted = new StringBuilder();
        while (matcher.find()) {
            String segment =
                    matcher.group(1)
                            .replace("\\n", "\n")
                            .replace("\\(", "(")
                            .replace("\\)", ")")
                            .replace("\\\\", "\\")
                            .trim();
            if (!segment.isEmpty()) {
                if (!extracted.isEmpty()) {
                    extracted.append('\n');
                }
                extracted.append(segment);
            }
        }
        if (extracted.isEmpty()) {
            throw new KnowledgePipelineException(
                    KnowledgeFailureStep.PARSE_DOCUMENT,
                    "PDF 文档未包含可提取的文本流（可能为纯扫描件或受保护文档）");
        }
        return extracted.toString();
    }

    private List<ParsedClause> parseStructuredClauses(String text) {
        String[] lines = text.split("\n");
        List<ParsedClause> result = new ArrayList<>();
        Set<String> usedKeys = new HashSet<>();

        String currentChapter = null;
        String currentTitle = null;
        StringBuilder currentBody = new StringBuilder();

        for (String rawLine : lines) {
            String line = rawLine.trim();
            Matcher headingMatcher = HEADING_PATTERN.matcher(line);
            if (headingMatcher.matches()) {
                int level = headingMatcher.group(1).length();
                String title = headingMatcher.group(2).trim();
                if (level == 1) {
                    flushClause(result, usedKeys, currentChapter, currentTitle, currentBody);
                    currentChapter = title;
                    currentTitle = null;
                    currentBody.setLength(0);
                } else {
                    flushClause(result, usedKeys, currentChapter, currentTitle, currentBody);
                    currentTitle = title;
                    currentBody.setLength(0);
                }
                continue;
            }

            Matcher articleMatcher = CHINESE_ARTICLE_PATTERN.matcher(line);
            if (articleMatcher.matches() && currentBody.length() > 0) {
                flushClause(result, usedKeys, currentChapter, currentTitle, currentBody);
                currentTitle = line;
                currentBody.setLength(0);
                continue;
            }

            if (articleMatcher.matches() && currentTitle == null) {
                currentTitle = line;
                continue;
            }

            if (line.isEmpty()) {
                if (currentBody.length() > 0 && currentBody.charAt(currentBody.length() - 1) != '\n') {
                    currentBody.append('\n');
                }
            } else {
                if (currentBody.length() > 0 && currentBody.charAt(currentBody.length() - 1) != '\n') {
                    currentBody.append('\n');
                }
                currentBody.append(line);
            }
        }
        flushClause(result, usedKeys, currentChapter, currentTitle, currentBody);

        if (!result.isEmpty()) {
            return result;
        }

        // Fallback: split non-empty paragraphs as numbered clauses
        String[] paragraphs = text.split("\\n\\s*\\n");
        int idx = 0;
        for (String paragraph : paragraphs) {
            String trimmed = paragraph.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            idx++;
            String key = "CLAUSE-" + idx;
            String title = "第" + idx + "条 正文段落";
            result.add(new ParsedClause(result.size(), key, title, title, trimmed));
        }
        return result;
    }

    private void flushClause(
            List<ParsedClause> result,
            Set<String> usedKeys,
            String chapter,
            String title,
            StringBuilder bodyBuilder) {
        String body = bodyBuilder.toString().trim();
        if (body.isEmpty()) {
            return;
        }
        int order = result.size();
        String effectiveTitle =
                (title != null && !title.isBlank())
                        ? title
                        : (chapter != null && !chapter.isBlank() ? chapter : "第" + (order + 1) + "条");
        String locator =
                (chapter != null && !chapter.isBlank() && !chapter.equals(effectiveTitle))
                        ? chapter + " > " + effectiveTitle
                        : effectiveTitle;
        String baseKey = deriveClauseKey(effectiveTitle, order + 1);
        String uniqueKey = baseKey;
        int suffix = 2;
        while (!usedKeys.add(uniqueKey)) {
            uniqueKey = baseKey + "-" + suffix++;
        }
        result.add(
                new ParsedClause(
                        order,
                        truncate(uniqueKey, 64),
                        truncate(effectiveTitle, 200),
                        truncate(locator, 255),
                        body));
    }

    private static String deriveClauseKey(String title, int fallbackOrdinal) {
        Matcher matcher = CHINESE_ARTICLE_PATTERN.matcher(title);
        if (matcher.matches()) {
            String num = normalizeArticleNumber(matcher.group(1));
            return "ART-" + num;
        }
        return "CLAUSE-" + fallbackOrdinal;
    }

    private static String normalizeArticleNumber(String raw) {
        if (raw.matches("\\d+")) {
            return raw;
        }
        return switch (raw) {
            case "一" -> "1";
            case "二" -> "2";
            case "三" -> "3";
            case "四" -> "4";
            case "五" -> "5";
            case "六" -> "6";
            case "七" -> "7";
            case "八" -> "8";
            case "九" -> "9";
            case "十" -> "10";
            default -> raw;
        };
    }

    private static String truncate(String value, int maxLen) {
        if (value == null || value.length() <= maxLen) {
            return value;
        }
        return value.substring(0, maxLen);
    }
}
