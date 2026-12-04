package com.campuswatch.framework.common.testing;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class LatencyBenchmarkTest {

    @Test
    void measuresWarmupAndIterationsAndFormatsReport() {
        AtomicInteger calls = new AtomicInteger(0);

        LatencyBenchmark.BenchmarkReport report =
                LatencyBenchmark.measure(
                        "mock-rag-search",
                        2,
                        10,
                        () -> {
                            int n = calls.incrementAndGet();
                            if (n == 5) {
                                throw new IllegalStateException("simulated error");
                            }
                            return n;
                        });

        assertThat(calls.get()).isEqualTo(12);
        assertThat(report.sampleCount()).isEqualTo(10);
        assertThat(report.successCount()).isEqualTo(9);
        assertThat(report.errorCount()).isEqualTo(1);
        assertThat(report.errorRate()).isEqualTo(0.1);
        assertThat(report.maxMs()).isGreaterThanOrEqualTo(report.p95Ms());
        assertThat(report.toMarkdownRow()).contains("| mock-rag-search | 10 | 1 | 10.00% |");
    }

    @Test
    void summarizesPreRecordedSamples() {
        LatencyBenchmark.BenchmarkReport report =
                LatencyBenchmark.summarize(
                        "sse-ttft",
                        List.of(
                                new LatencyBenchmark.Sample(true, 10_000_000L),
                                new LatencyBenchmark.Sample(true, 20_000_000L),
                                new LatencyBenchmark.Sample(true, 30_000_000L),
                                new LatencyBenchmark.Sample(true, 40_000_000L)));

        assertThat(report.minMs()).isEqualTo(10.0);
        assertThat(report.meanMs()).isEqualTo(25.0);
        assertThat(report.p50Ms()).isEqualTo(20.0);
        assertThat(report.p95Ms()).isEqualTo(40.0);
        assertThat(report.maxMs()).isEqualTo(40.0);
    }
}
