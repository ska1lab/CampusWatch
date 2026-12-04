package com.campuswatch.module.knowledge.service;

import com.campuswatch.module.knowledge.config.KnowledgeProperties;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Deterministic local feature-hashing embedding adapter using character n-grams and word tokens.
 * Enables offline development, deterministic unit tests, and CI pgvector cosine-similarity tests
 * without calling external LLM APIs.
 */
@Component
@ConditionalOnProperty(
        prefix = "campuswatch.knowledge",
        name = "embedding-mode",
        havingValue = "deterministic",
        matchIfMissing = true)
public class DeterministicHashEmbeddingAdapter implements KnowledgeEmbeddingPort {

    private final int dimensions;

    @Autowired
    public DeterministicHashEmbeddingAdapter(KnowledgeProperties properties) {
        this(properties.getEmbeddingDimensions());
    }

    public DeterministicHashEmbeddingAdapter(int dimensions) {
        if (dimensions <= 0) {
            throw new IllegalArgumentException("Embedding dimensions must be positive");
        }
        this.dimensions = dimensions;
    }

    @Override
    public int dimensions() {
        return dimensions;
    }

    @Override
    public float[] embed(String text) {
        float[] vector = new float[dimensions];
        if (text == null || text.isBlank()) {
            vector[0] = 1.0f;
            return vector;
        }
        String normalized = normalize(text);
        if (normalized.isEmpty()) {
            vector[0] = 1.0f;
            return vector;
        }

        // Character unigrams, bigrams, and trigrams (effective for Chinese + mixed CJK/ASCII text)
        for (int i = 0; i < normalized.length(); i++) {
            char ch = normalized.charAt(i);
            if (!Character.isWhitespace(ch)) {
                addFeature(vector, "u:" + ch, 1.0f);
                if (i + 1 < normalized.length() && !Character.isWhitespace(normalized.charAt(i + 1))) {
                    addFeature(vector, "b:" + normalized.substring(i, i + 2), 2.5f);
                }
                if (i + 2 < normalized.length()
                        && !Character.isWhitespace(normalized.charAt(i + 1))
                        && !Character.isWhitespace(normalized.charAt(i + 2))) {
                    addFeature(vector, "t:" + normalized.substring(i, i + 3), 3.0f);
                }
            }
        }

        // Alphanumeric tokens for codes/English terms
        String[] tokens = normalized.split("\\s+");
        for (String token : tokens) {
            if (token.length() >= 2) {
                addFeature(vector, "w:" + token, 2.0f);
            }
        }

        return l2Normalize(vector);
    }

    private void addFeature(float[] vector, String feature, float weight) {
        int hash = fnv1a32(feature);
        int bucket = Math.floorMod(hash, dimensions);
        float sign = ((hash >>> 31) == 0) ? 1.0f : -1.0f;
        vector[bucket] += sign * weight;
    }

    private static int fnv1a32(String input) {
        byte[] bytes = input.getBytes(StandardCharsets.UTF_8);
        int hash = 0x811c9dc5;
        for (byte b : bytes) {
            hash ^= (b & 0xff);
            hash *= 0x01000193;
        }
        return hash;
    }

    private static float[] l2Normalize(float[] vector) {
        double sumSq = 0.0;
        for (float v : vector) {
            sumSq += (double) v * (double) v;
        }
        if (sumSq <= 0.0) {
            vector[0] = 1.0f;
            return vector;
        }
        double norm = Math.sqrt(sumSq);
        for (int i = 0; i < vector.length; i++) {
            vector[i] = (float) (vector[i] / norm);
        }
        return vector;
    }

    private static String normalize(String text) {
        StringBuilder sb = new StringBuilder(text.length());
        String lower = text.toLowerCase(Locale.ROOT);
        for (int i = 0; i < lower.length(); i++) {
            char ch = lower.charAt(i);
            if (Character.isLetterOrDigit(ch) || Character.UnicodeScript.of(ch) == Character.UnicodeScript.HAN) {
                sb.append(ch);
            } else {
                sb.append(' ');
            }
        }
        return sb.toString().trim().replaceAll("\\s+", " ");
    }
}
