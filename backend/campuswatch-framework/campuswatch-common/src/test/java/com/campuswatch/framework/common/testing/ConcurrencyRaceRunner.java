package com.campuswatch.framework.common.testing;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

/**
 * Reusable concurrent race-condition runner for integration and unit tests
 * (e.g., S02 confirmation replay, S03 version retry, S06 batch dispatch, S07 closure/review races).
 * Releases all worker threads simultaneously via a latch barrier and aggregates success/conflict counts and latencies.
 */
public final class ConcurrencyRaceRunner {

    private ConcurrencyRaceRunner() {}

    public enum OutcomeCategory {
        SUCCESS,
        CONFLICT,
        ERROR
    }

    public record AttemptOutcome<T>(
            int threadIndex,
            OutcomeCategory category,
            T result,
            Throwable error,
            long durationNanos) {}

    public record RaceSummary<T>(
            int totalAttempts,
            int successCount,
            int conflictCount,
            int errorCount,
            List<AttemptOutcome<T>> outcomes,
            double totalWallMillis,
            double minLatencyMillis,
            double p50LatencyMillis,
            double p95LatencyMillis,
            double maxLatencyMillis) {

        public String formatSummary() {
            return String.format(
                    "attempts=%d, success=%d, conflict=%d, error=%d, wall=%.2fms, p50=%.2fms, p95=%.2fms, max=%.2fms",
                    totalAttempts,
                    successCount,
                    conflictCount,
                    errorCount,
                    totalWallMillis,
                    p50LatencyMillis,
                    p95LatencyMillis,
                    maxLatencyMillis);
        }
    }

    @FunctionalInterface
    public interface ThrowingIntAction<T> {
        T execute(int threadIndex) throws Exception;
    }

    public static RaceSummary<Integer> runHttpStatusRace(
            int threads, ThrowingIntAction<Integer> statusSupplier) {
        return runRace(
                threads,
                statusSupplier,
                status -> status != null && status == 409,
                error -> false);
    }

    public static <T> RaceSummary<T> runRace(
            int threads,
            ThrowingIntAction<T> action,
            Predicate<T> isConflictResult,
            Predicate<Throwable> isConflictError) {
        if (threads < 2) {
            throw new IllegalArgumentException("threads must be >= 2 to trigger contention");
        }
        CountDownLatch readyLatch = new CountDownLatch(threads);
        CountDownLatch startLatch = new CountDownLatch(1);
        List<Future<AttemptOutcome<T>>> futures = new ArrayList<>(threads);

        long wallStart = System.nanoTime();
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            for (int i = 0; i < threads; i++) {
                final int threadIndex = i;
                futures.add(pool.submit(() -> executeAttempt(
                        threadIndex, readyLatch, startLatch, action, isConflictResult, isConflictError)));
            }
            if (!readyLatch.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Worker threads did not reach race barrier in time");
            }
            startLatch.countDown();

            List<AttemptOutcome<T>> outcomes = new ArrayList<>(threads);
            for (Future<AttemptOutcome<T>> future : futures) {
                outcomes.add(future.get());
            }
            long wallDurationNanos = System.nanoTime() - wallStart;
            return summarize(outcomes, wallDurationNanos);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted during concurrency race", ex);
        } catch (ExecutionException ex) {
            throw new IllegalStateException("Unexpected race runner failure", ex.getCause());
        }
    }

    private static <T> AttemptOutcome<T> executeAttempt(
            int threadIndex,
            CountDownLatch readyLatch,
            CountDownLatch startLatch,
            ThrowingIntAction<T> action,
            Predicate<T> isConflictResult,
            Predicate<Throwable> isConflictError) {
        readyLatch.countDown();
        try {
            startLatch.await();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return new AttemptOutcome<>(threadIndex, OutcomeCategory.ERROR, null, ex, 0L);
        }
        long startNanos = System.nanoTime();
        try {
            T value = action.execute(threadIndex);
            long duration = System.nanoTime() - startNanos;
            OutcomeCategory category =
                    isConflictResult.test(value) ? OutcomeCategory.CONFLICT : OutcomeCategory.SUCCESS;
            return new AttemptOutcome<>(threadIndex, category, value, null, duration);
        } catch (Throwable ex) {
            long duration = System.nanoTime() - startNanos;
            OutcomeCategory category =
                    isConflictError.test(ex) ? OutcomeCategory.CONFLICT : OutcomeCategory.ERROR;
            return new AttemptOutcome<>(threadIndex, category, null, ex, duration);
        }
    }

    private static <T> RaceSummary<T> summarize(List<AttemptOutcome<T>> outcomes, long wallDurationNanos) {
        int successCount = 0;
        int conflictCount = 0;
        int errorCount = 0;
        long[] durations = new long[outcomes.size()];
        for (int i = 0; i < outcomes.size(); i++) {
            AttemptOutcome<T> outcome = outcomes.get(i);
            durations[i] = outcome.durationNanos();
            switch (outcome.category()) {
                case SUCCESS -> successCount++;
                case CONFLICT -> conflictCount++;
                case ERROR -> errorCount++;
            }
        }
        Arrays.sort(durations);
        return new RaceSummary<>(
                outcomes.size(),
                successCount,
                conflictCount,
                errorCount,
                List.copyOf(outcomes),
                nanosToMillis(wallDurationNanos),
                nanosToMillis(durations[0]),
                nanosToMillis(percentile(durations, 0.50)),
                nanosToMillis(percentile(durations, 0.95)),
                nanosToMillis(durations[durations.length - 1]));
    }

    static long percentile(long[] sortedValues, double quantile) {
        if (sortedValues.length == 0) {
            return 0L;
        }
        int index = (int) Math.ceil(quantile * sortedValues.length) - 1;
        int bounded = Math.max(0, Math.min(index, sortedValues.length - 1));
        return sortedValues[bounded];
    }

    static double nanosToMillis(long nanos) {
        return nanos / 1_000_000.0;
    }
}
