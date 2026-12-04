package com.campuswatch.module.knowledge.service;

import java.util.Locale;

/**
 * Formats float arrays into pgvector literal syntax (e.g. "[0.123456,-0.500000]").
 */
public final class VectorLiteralFormatter {

    private VectorLiteralFormatter() {}

    public static String format(float[] vector) {
        if (vector == null || vector.length == 0) {
            throw new IllegalArgumentException("Vector must not be empty");
        }
        StringBuilder sb = new StringBuilder(vector.length * 10);
        sb.append('[');
        for (int i = 0; i < vector.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            float val = Float.isFinite(vector[i]) ? vector[i] : 0.0f;
            sb.append(String.format(Locale.ROOT, "%.6f", val));
        }
        sb.append(']');
        return sb.toString();
    }
}
