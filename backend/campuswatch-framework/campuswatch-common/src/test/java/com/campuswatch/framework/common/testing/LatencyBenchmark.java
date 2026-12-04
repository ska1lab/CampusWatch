package com.campuswatch.framework.common.testing;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * Lightweight latency and error-rate collector for repeatable local/CI performance evidence
 * (e.g., S03 retrieval latency, S05/S06 TTFT and full-stream timing, S10 dashboard benchmarks).
 */
public final class LatencyBenchmark {

    private LatencyBenchmark() {}

    public record Sample(boolean success, long durationNanos) {}

    public record BenchmarkReport(
            String name,
            int sampleCount,
            int successCount,
            int errorCount,
            double errorRate,
            double minMs,
            double meanMs,
            double p50Ms,
            double p95Ms,
            double p99Ms,
            double maxMs) {

        public String toMarkdownRow() {
            return String.format(
                    "| %s | %d | %d | %.2f%% | %.2f | %.2f | %.2f | %.2f | %.2f |",
                    name,
                    sampleCount,
                    errorCount,
                    errorRate * 100.0,
                    minMs,
                    meanMs,
                    p50Ms,
                    p95Ms,
                    maxMs);
        }
    }

    public static BenchmarkReport measure(
            String name, int warmupIterations, int measuredIterations, Callable<?> operation) {
        if (warmupIterations < 0) {
            throw new IllegalArgumentException("warmupIterations must be >= 0");
        }
        if (measuredIterations <= 0) {
            throw new IllegalArgumentException("measuredIterations must be > 0");
        }
        for (int i = 0; i < warmupIterations; i++) {
            try {
                operation.call();
            } catch (Exception ignored) {
                // Warmup failures do not pollute measured statistics
            }
        }
        List<Sample> samples = new ArrayList<>(measuredIterations);
        for (int i = 0; i < measuredIterations; i++) {
            long start = System.nanoTime();
            boolean success = true;
            try {
                operation.call();
            } catch (Exception ex) {
                success = false;
            }
            long duration = System.nanoTime() - start;
            samples.add(new Sample(success, duration));
        }
        return summarize(name, samples);
    }

    public static BenchmarkReport summarize(String name, List<Sample> samples) {
        if (samples == null || samples.isEmpty()) {
            throw new IllegalArgumentException("samples must not be empty");
        }
        int successCount = 0;
        int errorCount = 0;
        long sumNanos = 0L;
        long[] durations = new long[samples.size()];
        for (int i = 0; i < samples.size(); i++) {
            Sample sample = samples.get(i);
            durations[i] = sample.durationNanos();
            sumNanos += sample.durationNanos();
            if (sample.success()) {
                successCount++;
            } else {
                errorCount++;
            }
        }
        Arrays.sort(durations);
        int count = samples.size();
        return new BenchmarkReport(
                name,
                count,
                successCount,
                errorCount,
                (double) errorCount / count,
                ConcurrencyRaceRunner.nanosToMillis(durations[0]),
                ConcurrencyRaceRunner.nanosToMillis(sumNanos / count),
                ConcurrencyRaceRunner.nanosToMillis(ConcurrencyRaceRunner.percentile(durations, 0.50)),
                ConcurrencyRaceRunner.nanosToMillis(ConcurrencyRaceRunner.percentile(durations, 0.95)),
                ConcurrencyRaceRunner.nanosToMillis(ConcurrencyRaceRunner.percentile(durations, 0.99)),
                ConcurrencyRaceRunner.nanosToMillis(durations[count - 1]));
    }
}
