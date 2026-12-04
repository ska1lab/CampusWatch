package com.campuswatch.framework.common.testing;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class ConcurrencyRaceRunnerTest {

    @Test
    void aggregatesExactSingleWinnerAndConflictsUnderContention() {
        AtomicBoolean claimed = new AtomicBoolean(false);

        ConcurrencyRaceRunner.RaceSummary<Integer> summary =
                ConcurrencyRaceRunner.runHttpStatusRace(
                        8,
                        threadIndex -> claimed.compareAndSet(false, true) ? 200 : 409);

        assertThat(summary.totalAttempts()).isEqualTo(8);
        assertThat(summary.successCount()).isEqualTo(1);
        assertThat(summary.conflictCount()).isEqualTo(7);
        assertThat(summary.errorCount()).isZero();
        assertThat(summary.totalWallMillis()).isGreaterThanOrEqualTo(0.0);
        assertThat(summary.p95LatencyMillis()).isGreaterThanOrEqualTo(summary.minLatencyMillis());
        assertThat(summary.formatSummary()).contains("success=1", "conflict=7", "error=0");
    }

    @Test
    void classifiesConflictExceptionsAndErrorsSeparately() {
        AtomicInteger counter = new AtomicInteger(0);

        ConcurrencyRaceRunner.RaceSummary<String> summary =
                ConcurrencyRaceRunner.runRace(
                        6,
                        (int idx) -> {
                            int seq = counter.getAndIncrement();
                            if (seq == 0) {
                                return "OK";
                            }
                            if (seq <= 4) {
                                throw new IllegalStateException("STALE_VERSION");
                            }
                            throw new RuntimeException("UNEXPECTED");
                        },
                        result -> false,
                        err -> err instanceof IllegalStateException
                                && "STALE_VERSION".equals(err.getMessage()));

        assertThat(summary.successCount()).isEqualTo(1);
        assertThat(summary.conflictCount()).isEqualTo(4);
        assertThat(summary.errorCount()).isEqualTo(1);
    }
}
