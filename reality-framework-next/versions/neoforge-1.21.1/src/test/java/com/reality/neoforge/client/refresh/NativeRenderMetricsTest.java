package com.reality.neoforge.client.refresh;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NativeRenderMetricsTest {
    @Test void tracksCompletedFailedAndInFlightWithoutResettingActiveWork() {
        var metrics = new NativeRenderMetrics();
        metrics.compilationStarted();
        metrics.compilationStarted();
        metrics.compilationFinished(40, true);
        assertEquals(1, metrics.snapshot().inFlight());
        metrics.compilationFinished(70, false);
        var result = metrics.snapshot();
        assertEquals(2, result.started());
        assertEquals(1, result.completed());
        assertEquals(1, result.failed());
        assertEquals(0, result.inFlight());
        assertEquals(110, result.compileNanos());
        assertEquals(70, result.maxCompileNanos());
        assertThrows(IllegalStateException.class, () -> metrics.compilationFinished(1, true));
    }

    @Test void failedUploadsDoNotCountBytesAsSuccessfullySubmitted() {
        var metrics = new NativeRenderMetrics();
        metrics.uploaded(1000, 5, true);
        metrics.uploaded(500, 8, false);
        var result = metrics.snapshot();
        assertEquals(2, result.uploads());
        assertEquals(1, result.failedUploads());
        assertEquals(1000, result.bytes());
        assertEquals(13, result.uploadNanos());
        assertEquals(8, result.maxUploadNanos());
    }

    @Test void parallelCompletionsHaveConsistentCounts() throws Exception {
        var metrics = new NativeRenderMetrics();
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(4)) {
            var jobs = new java.util.ArrayList<java.util.concurrent.Future<?>>();
            for (int t = 0; t < 4; t++) jobs.add(pool.submit(() -> {
                for (int i = 0; i < 1000; i++) {
                    metrics.compilationStarted();
                    metrics.compilationFinished(10, i % 2 == 0);
                    metrics.uploaded(20, 2, true);
                }
            }));
            for (var job : jobs) job.get();
        }
        var result = metrics.snapshot();
        assertEquals(4000, result.started());
        assertEquals(2000, result.completed());
        assertEquals(2000, result.failed());
        assertEquals(0, result.inFlight());
        assertEquals(40000, result.compileNanos());
        assertEquals(80000, result.bytes());
    }
}
