package com.reality.neoforge.client.work;

import com.reality.common.creator.building.cache.BuildingCacheBlob;
import com.reality.common.creator.building.cache.BuildingSectionManifest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Real immutable composition/encoding/hash work through the production bounded worker.
 * Tokens stand in for already-resolved immutable BlockState references; this deliberately
 * does NOT measure registry parsing, disk, network, Minecraft world application or GPU work.
 * Timing regressions are reported, not turned into flaky correctness thresholds.
 */
@Timeout(90)
class BoundedCompositionPipelineTest {
    private static final long RETAINED_LIMIT = 16L * 1024 * 1024;
    private static final int OPERATIONS = 64;
    private static volatile Object consumed;
    private record StateToken(String state, int id) {}
    private record Layer(BuildingCacheBlob blob, StateToken[] states) {}
    private record Fixture(String label, List<Layer> layers, StateToken[] expectedStates,
                           BuildingCacheBlob expected, String hash, long bytes, int remapHash) {}
    private record Output(BuildingCacheBlob blob, byte[] encoded, StateToken[] states) {}
    private record Completion(Output output, long queueNs, long workNs, long cpuNs, long allocatedBytes) {}
    private record Sample(long elapsedNs, double queueNs, double workNs, long latencyP95Ns,
                          long firstResultNs, double cpuNs, double allocatedBytes,
                          double commitNs, long checksum) {}

    private static final class CommitQueue implements Executor {
        private final BlockingQueue<Runnable> queue = new LinkedBlockingQueue<>();
        @Override public void execute(Runnable command) { queue.add(command); }
        void runNext() throws InterruptedException {
            var command = queue.poll(10, TimeUnit.SECONDS);
            assertNotNull(command, "A bounded admitted composition must finish");
            command.run();
        }
    }

    private static final class Counters {
        private final java.lang.management.ThreadMXBean threads = ManagementFactory.getThreadMXBean();
        private final com.sun.management.ThreadMXBean allocation;
        private final boolean cpu;
        Counters() {
            boolean enabled = false;
            try {
                if (threads.isCurrentThreadCpuTimeSupported()) {
                    if (!threads.isThreadCpuTimeEnabled()) threads.setThreadCpuTimeEnabled(true);
                    enabled = threads.isThreadCpuTimeEnabled();
                }
            } catch (SecurityException | UnsupportedOperationException ignored) {}
            cpu = enabled;
            com.sun.management.ThreadMXBean candidate = threads instanceof com.sun.management.ThreadMXBean bean ? bean : null;
            try {
                if (candidate != null && candidate.isThreadAllocatedMemorySupported()) {
                    if (!candidate.isThreadAllocatedMemoryEnabled()) candidate.setThreadAllocatedMemoryEnabled(true);
                    if (!candidate.isThreadAllocatedMemoryEnabled()) candidate = null;
                } else candidate = null;
            } catch (SecurityException | UnsupportedOperationException ignored) { candidate = null; }
            allocation = candidate;
        }
        long cpu() { return cpu ? threads.getCurrentThreadCpuTime() : -1; }
        long bytes() { return allocation == null ? -1 : allocation.getThreadAllocatedBytes(Thread.currentThread().threadId()); }
    }

    private static Fixture fixture(String label, int layers, int topStride, int seed) throws IOException {
        var tokens = new HashMap<String, StateToken>();
        var source = new ArrayList<Layer>();
        var raw = new ArrayList<String[]>();
        var masks = new ArrayList<BitSet>();
        long retained = 0;
        for (int layer = 0; layer < layers; layer++) {
            String[] states = new String[BuildingCacheBlob.CELLS];
            var references = new StateToken[states.length];
            var managed = new BitSet(states.length);
            int stride = layer == layers - 1 ? 1 : topStride;
            for (int cell = Math.floorMod(layer + seed, stride); cell < states.length; cell += stride) {
                String state = (cell + seed + layer) % 17 == 0 ? "minecraft:air"
                        : "fixture:state_" + layer + "_" + ((cell + seed) & 63) + "[facing=north]";
                states[cell] = state;
                references[cell] = tokens.computeIfAbsent(state, key -> new StateToken(key, tokens.size() + 1));
                if ((cell + layer + seed) % 3 != 0) managed.set(cell);
            }
            var blob = new BuildingCacheBlob(states, managed);
            source.add(new Layer(blob, references)); raw.add(states); masks.add(managed);
            retained += blob.estimatedBytes() + 16448; // Same blob + resolved-reference allowance as Warm.
        }
        // Independent cell-first reference, not another call to production compose.
        String[] states = new String[BuildingCacheBlob.CELLS];
        var references = new StateToken[states.length];
        var managed = new BitSet(states.length);
        for (int cell = 0; cell < states.length; cell++) {
            for (int layer = 0; layer < layers; layer++) {
                if (raw.get(layer)[cell] == null) continue;
                states[cell] = raw.get(layer)[cell]; references[cell] = source.get(layer).states[cell];
                managed.set(cell, masks.get(layer).get(cell)); break;
            }
        }
        var expected = new BuildingCacheBlob(states, managed);
        return new Fixture(label, List.copyOf(source), references, expected,
                BuildingCacheBlob.hash(expected.encode()), retained, Arrays.hashCode(references));
    }

    /** Matches ClientBuildingCache's pure compose -> encode/hash verify -> reference remap. */
    private static Output compose(Fixture fixture) throws IOException {
        var blob = BuildingSectionManifest.compose(fixture.layers.stream().map(Layer::blob).toList());
        byte[] encoded = blob.encode();
        BuildingCacheBlob.verify(fixture.hash, encoded);
        var states = new StateToken[BuildingCacheBlob.CELLS];
        for (var layer : fixture.layers)
            for (int cell = layer.blob.nextCell(0); cell >= 0; cell = layer.blob.nextCell(cell + 1))
                if (states[cell] == null) states[cell] = layer.states[cell];
        return new Output(blob, encoded, states);
    }

    private static Completion measured(Fixture fixture, long admitted, Counters counters) throws IOException {
        long started = System.nanoTime(), cpu = counters.cpu(), allocated = counters.bytes();
        var output = compose(fixture);
        long cpuAfter = counters.cpu(), bytesAfter = counters.bytes();
        return new Completion(output, started - admitted, System.nanoTime() - started,
                cpu < 0 || cpuAfter < 0 ? -1 : cpuAfter - cpu,
                allocated < 0 || bytesAfter < 0 ? -1 : bytesAfter - allocated);
    }

    private static void assertOutput(Fixture fixture, Output output) throws IOException {
        assertArrayEquals(fixture.expected.encode(), output.encoded);
        assertEquals(fixture.expected.cellCount(), output.blob.cellCount());
        for (int cell = 0; cell < BuildingCacheBlob.CELLS; cell++) {
            assertSame(fixture.expectedStates[cell], output.states[cell], "State references retain first-layer priority");
            assertEquals(fixture.expected.state(cell), output.blob.state(cell));
            assertEquals(fixture.expected.managed(cell), output.blob.managed(cell));
        }
    }

    @Test void productionCompositionAndRemapStayEquivalentWithTwoWorkers() throws Exception {
        var commits = new CommitQueue(); var expected = List.of(
                fixture("single", 1, 1, 0), fixture("sparse", 2, 127, 1),
                fixture("mixed", 8, 5, 2), fixture("overlap", 32, 1, 3));
        var committed = new ArrayList<String>();
        try (var work = new BoundedCompositionWork<Output>(2, RETAINED_LIMIT, commits)) {
            int next = 0;
            while (committed.size() < expected.size()) {
                while (next < expected.size() && work.inFlight() < 2) {
                    var input = expected.get(next++);
                    assertTrue(work.submit(input.label, input.bytes, 2, () -> compose(input), (output, error) -> {
                        assertNull(error);
                        try { assertOutput(input, output); } catch (IOException failure) { throw new AssertionError(failure); }
                        consumed = output; committed.add(input.label);
                    }));
                    assertTrue(work.retainedBytes() <= RETAINED_LIMIT);
                }
                commits.runNext();
            }
            assertEquals(0, work.inFlight()); assertEquals(0, work.retainedBytes());
            assertEquals(Set.of("single", "sparse", "mixed", "overlap"), Set.copyOf(committed));
        }
    }

    private static Sample measure(BoundedCompositionWork<Completion> work, CommitQueue commits,
                                  List<Fixture> fixtures, int allowed, Counters counters) throws Exception {
        assertEquals(0, work.inFlight()); assertTrue(commits.queue.isEmpty());
        var latencies = new long[OPERATIONS];
        long[] total = new long[7]; // queue, work, CPU, allocation, commit, checksum, first result.
        boolean[] available = {true, true};
        int[] completed = {0};
        long started = System.nanoTime();
        int submitted = 0;
        while (completed[0] < OPERATIONS) {
            while (submitted < OPERATIONS && work.inFlight() < allowed) {
                var input = fixtures.get(submitted % fixtures.size());
                long admitted = System.nanoTime();
                String key = "operation-" + submitted++;
                assertTrue(work.submit(key, input.bytes, allowed, () -> measured(input, admitted, counters), (result, error) -> {
                    long commitStarted = System.nanoTime();
                    assertNull(error);
                    assertNotNull(result);
                    // Consume the complete remapped output, not just a null check.
                    int remap = Arrays.hashCode(result.output.states);
                    assertEquals(input.remapHash, remap);
                    consumed = result.output;
                    total[0] += result.queueNs; total[1] += result.workNs;
                    if (result.cpuNs < 0) available[0] = false; else total[2] += result.cpuNs;
                    if (result.allocatedBytes < 0) available[1] = false; else total[3] += result.allocatedBytes;
                    total[5] += remap + (long) input.hash.hashCode() + result.output.blob.cellCount();
                    long now = System.nanoTime();
                    latencies[completed[0]++] = now - admitted;
                    if (total[6] == 0) total[6] = now - started;
                    total[4] += now - commitStarted;
                }));
            }
            commits.runNext();
        }
        long elapsed = System.nanoTime() - started;
        assertEquals(0, work.inFlight()); assertEquals(0, work.retainedBytes()); assertTrue(commits.queue.isEmpty());
        long checksum = 0;
        for (int index = 0; index < OPERATIONS; index++) {
            var input = fixtures.get(index % fixtures.size());
            checksum += input.remapHash + (long) input.hash.hashCode() + input.expected.cellCount();
        }
        assertEquals(checksum, total[5]);
        Arrays.sort(latencies);
        return new Sample(elapsed, total[0] / (double) OPERATIONS, total[1] / (double) OPERATIONS,
                latencies[(int) Math.ceil(OPERATIONS * .95) - 1], total[6],
                available[0] ? total[2] / (double) OPERATIONS : -1,
                available[1] ? total[3] / (double) OPERATIONS : -1,
                total[4] / (double) OPERATIONS, checksum);
    }

    private static void print(String fixture, int round, int allowed, Sample sample) {
        System.out.printf(Locale.ROOT,
                "COMPOSITION_WORK_BENCH fixture=%s round=%d allowed=%d operations=%d elapsedNs=%d nsPerOp=%.2f opsPerSecond=%.2f meanQueueNs=%.2f meanWorkNs=%.2f latencyP95Ns=%d firstResultNs=%d workerCpuNsPerOp=%.2f workerBytesPerOp=%.2f commitNsPerOp=%.2f checksum=%d%n",
                fixture, round, allowed, OPERATIONS, sample.elapsedNs, sample.elapsedNs / (double) OPERATIONS,
                OPERATIONS * 1e9 / sample.elapsedNs, sample.queueNs, sample.workNs, sample.latencyP95Ns,
                sample.firstResultNs, sample.cpuNs, sample.allocatedBytes, sample.commitNs, sample.checksum);
    }

    private static double median(long[] values) {
        var sorted = values.clone(); Arrays.sort(sorted); return sorted[sorted.length / 2];
    }

    @Test void boundedInterleavedRealPipelineBenchmarkReportsPositiveAndNegativeResults() throws Exception {
        var counters = new Counters();
        for (int[] configuration : new int[][]{{2, 127}, {8, 5}, {32, 1}}) {
            String label = "layers" + configuration[0] + "-stride" + configuration[1];
            var inputs = new ArrayList<Fixture>();
            for (int seed = 0; seed < 4; seed++) inputs.add(fixture(label + "-" + seed, configuration[0], configuration[1], seed));
            assertTrue(inputs.stream().mapToLong(Fixture::bytes).max().orElseThrow() * 2 <= RETAINED_LIMIT);
            var commits = new CommitQueue();
            // Same hard-cap pool, inputs and commit executor. Only the allowance changes.
            try (var work = new BoundedCompositionWork<Completion>(2, RETAINED_LIMIT, commits)) {
                for (int warmup = 0; warmup < 4; warmup++) {
                    measure(work, commits, inputs, (warmup & 1) == 0 ? 1 : 2, counters);
                    measure(work, commits, inputs, (warmup & 1) == 0 ? 2 : 1, counters);
                }
                long[] serial = new long[7], parallel = new long[7];
                int slowerRounds = 0;
                for (int round = 0; round < 7; round++) {
                    Sample one, two;
                    if ((round & 1) == 0) {
                        one = measure(work, commits, inputs, 1, counters);
                        two = measure(work, commits, inputs, 2, counters);
                    } else {
                        two = measure(work, commits, inputs, 2, counters);
                        one = measure(work, commits, inputs, 1, counters);
                    }
                    serial[round] = one.elapsedNs; parallel[round] = two.elapsedNs;
                    if (two.elapsedNs > one.elapsedNs) slowerRounds++;
                    print(label, round, 1, one); print(label, round, 2, two);
                    System.out.printf(Locale.ROOT,
                            "COMPOSITION_WORK_PAIR fixture=%s round=%d wallChangePct=%.2f latencyP95ChangePct=%.2f workerCpuChangePct=%.2f allocationChangePct=%.2f%n",
                            label, round, (two.elapsedNs / (double) one.elapsedNs - 1) * 100,
                            (two.latencyP95Ns / (double) one.latencyP95Ns - 1) * 100,
                            one.cpuNs <= 0 || two.cpuNs < 0 ? Double.NaN : (two.cpuNs / one.cpuNs - 1) * 100,
                            one.allocatedBytes <= 0 || two.allocatedBytes < 0 ? Double.NaN : (two.allocatedBytes / one.allocatedBytes - 1) * 100);
                }
                double beforeMean = Arrays.stream(serial).average().orElseThrow();
                double afterMean = Arrays.stream(parallel).average().orElseThrow();
                System.out.printf(Locale.ROOT,
                        "COMPOSITION_WORK_SUMMARY fixture=%s pairs=7 operationsPerRound=%d serialMedianNs=%.2f parallelMedianNs=%.2f serialMeanNs=%.2f parallelMeanNs=%.2f medianChangePct=%.2f meanChangePct=%.2f slowerParallelRounds=%d syntheticImmutablePipelineOnly=true%n",
                        label, OPERATIONS, median(serial), median(parallel), beforeMean, afterMean,
                        (median(parallel) / median(serial) - 1) * 100, (afterMean / beforeMean - 1) * 100, slowerRounds);
            }
        }
    }
}
