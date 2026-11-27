package com.reality.neoforge.client.render.block;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.lighting.LightEngine;

import java.util.concurrent.*;
import java.util.function.LongFunction;

/**
 * Both vanilla decrease engines handle a level-one pull by reading six neighbours.
 * No stored value can be positive and <= 1 - 1, so this exact entry cannot write
 * light, add another decrease, or propagate down an empty section. A contiguous
 * run therefore shares one snapshot. It ends before any potentially mutating entry.
 */
public final class ParallelLightPulls {
    private static final String MODE = Boolean.getBoolean("reality.outerGodBenchmark")
            ? System.getenv("RF_OUTER_GOD_PARALLEL_PULLS") : "";
    private static final boolean RUN_AHEAD = "project-live".equals(MODE);
    public static final boolean PROJECT = RUN_AHEAD || "project".equals(MODE);
    public static final boolean ENABLED = PROJECT || Boolean.getBoolean("reality.outerGodBenchmark")
            && "1".equals(System.getenv("RF_OUTER_GOD_PARALLEL_PULLS"));
    private static final int WIDTH = Math.clamp(Runtime.getRuntime().availableProcessors() / 4, 1, 6);
    private static final int MIN = 256, MAX = 2048;
    private static final long PULL = LightEngine.QueueEntry.decreaseAllDirections(1);
    private static final Direction[] DIRECTIONS = Direction.values();
    private static final long[][] INCREASE = new long[16][DIRECTIONS.length];
    static {
        for (int level = 1; level <= 15; level++)
            for (Direction dir : DIRECTIONS)
                INCREASE[level][dir.ordinal()] = LightEngine.QueueEntry.increaseOnlyOneDirection(level, false, dir.getOpposite());
    }
    // Dedicated idle-expiring pool: joining on the render thread must never wait
    // behind a game task which itself needs a render callback.
    private static final class Workers {
        static final ThreadPoolExecutor pool = create();
        private static ThreadPoolExecutor create() {
            var pool = new ThreadPoolExecutor(WIDTH, WIDTH, 10, TimeUnit.SECONDS, new LinkedBlockingQueue<>(),
                    Thread.ofPlatform().daemon().name("Reality-light-pull-", 0).factory());
            pool.allowCoreThreadTimeOut(true);
            return pool;
        }
    }
    private static long batches, entries, workerEntries, captureNanos, parallelNanos, commitNanos, discarded, waiting, nativeWhileBusy;
    private static final java.util.concurrent.atomic.AtomicInteger active = new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicInteger peak = new java.util.concurrent.atomic.AtomicInteger();
    public record Diagnostics(long batches, long entries, long workerEntries, int poolWidth,
                              long captureNanos, long parallelNanos, long commitNanos, long discarded,
                              long waitingPolls, int concurrentProjects, boolean wholeProject, long nativeWhileBusy) {}
    public static Diagnostics diagnostics() {
        return new Diagnostics(batches, entries, workerEntries, WIDTH, captureNanos, parallelNanos, commitNanos,
                discarded, waiting, peak.get(), PROJECT, nativeWhileBusy);
    }
    @FunctionalInterface public interface Sink { void add(long position, long entry); }
    private final long[] positions = new long[PROJECT ? 32768 : MAX];
    private final int[] neighbours = new int[MAX];
    private int nativePrefix;

    public void beginPass() { nativePrefix = 0; }

    public int consume(ClientLightWorkQueue queue, LongFunction<DataLayer> lookup, Sink sink, LightFrameBudget.Ticket ticket) {
        if (PROJECT && pending != null) return collect(queue, lookup, sink, ticket);
        if (nativePrefix > 0) { nativePrefix--; return 0; }
        if (queue.size() < 2 * MIN || WIDTH < 2) return 0;
        int count = queue.copyMatchingPrefix(PULL, positions);
        if (count < MIN) {
            nativePrefix = count; // let the original loop handle this prefix and its delimiter
            return 0;
        }
        long start = System.nanoTime();
        var layers = snapshot(positions, count, lookup);
        long captured = System.nanoTime();
        if (PROJECT) {
            long[] input = java.util.Arrays.copyOf(positions, count);
            var job = new Project(input, layers);
            job.result = CompletableFuture.supplyAsync(() -> runProject(input, layers), Workers.pool);
            pending = job;
            captureNanos += captured - start;
            return RUN_AHEAD ? allowNative(job) : -1;
        }
        int lanes = Math.min(WIDTH, Math.max(2, count / 256));
        var tasks = new CompletableFuture<?>[lanes - 1];
        for (int lane = 1; lane < lanes; lane++) {
            int from = count * lane / lanes, to = count * (lane + 1) / lanes;
            tasks[lane - 1] = CompletableFuture.runAsync(() -> solve(layers, positions, neighbours, from, to), Workers.pool);
        }
        solve(layers, positions, neighbours, 0, count / lanes);
        CompletableFuture.allOf(tasks).join();
        long solved = System.nanoTime();
        for (int i = 0; i < count; i++) {
            long pos = queue.dequeueLong();
            queue.dequeueLong();
            emit(pos, neighbours[i], sink);
        }
        batches++; entries += count; workerEntries += count - count / lanes;
        captureNanos += captured - start; parallelNanos += solved - captured; commitNanos += System.nanoTime() - solved;
        return count;
    }

    private record Solved(int[] values, long nanos) {}
    private static final class Project {
        final long[] positions;
        final Long2ObjectOpenHashMap<DataLayer> layers;
        CompletableFuture<Solved> result;
        int next;
        boolean collected, applied;
        Project(long[] positions, Long2ObjectOpenHashMap<DataLayer> layers) {
            this.positions = positions;
            this.layers = layers;
        }
    }
    private Project pending;
    private int allowNative(Project job) {
        // The caller has already checked the frame ticket. Returning zero executes
        // exactly one native pair. Leave the remainder available to the worker.
        if (job.next < job.positions.length) {
            job.next++;
            nativeWhileBusy++;
        }
        return 0;
    }
    private static Solved runProject(long[] input, Long2ObjectOpenHashMap<DataLayer> layers) {
        peak.accumulateAndGet(active.incrementAndGet(), Math::max);
        try {
            long start = System.nanoTime();
            int[] values = new int[input.length];
            solve(layers, input, values, 0, input.length);
            return new Solved(values, System.nanoTime() - start);
        } finally { active.decrementAndGet(); }
    }
    private int collect(ClientLightWorkQueue queue, LongFunction<DataLayer> lookup, Sink sink, LightFrameBudget.Ticket ticket) {
        var job = pending;
        if (!job.result.isDone()) { waiting++; return RUN_AHEAD ? allowNative(job) : -1; }
        if (job.result.isCompletedExceptionally()) {
            pending = null;
            discarded++;
            nativePrefix = Math.max(0, job.positions.length - job.next - 1);
            return 0;
        }
        var solved = job.result.join();
        if (!job.collected) {
            parallelNanos += solved.nanos();
            job.collected = true;
        }
        if (job.next == job.positions.length) { pending = null; return 0; }
        long start = System.nanoTime();
        // The game may have applied a chunk packet between frames. Read the updating
        // map again; any difference leaves the remaining FIFO for native processing.
        int remaining = job.positions.length - job.next;
        if (!remainingMatches(queue, PULL, positions, job.positions, job.next)
                || !matches(job.layers, lookup)) {
            pending = null; discarded++; nativePrefix = remaining-1;
            commitNanos += System.nanoTime()-start;
            return 0;
        }
        if (!job.applied) { batches++; job.applied = true; }
        int before = job.next;
        do {
            long pos = queue.dequeueLong();
            queue.dequeueLong();
            emit(pos, solved.values()[job.next++], sink);
        } while (job.next < job.positions.length && ticket.step());
        int consumed = job.next-before;
        entries += consumed; workerEntries += consumed;
        if (job.next == job.positions.length) pending = null;
        commitNanos += System.nanoTime()-start;
        return consumed;
    }
    static boolean remainingMatches(ClientLightWorkQueue queue, long entry, long[] scratch, long[] input, int next) {
        int remaining = input.length - next;
        return queue.copyMatchingPrefix(entry, scratch) >= remaining
                && java.util.Arrays.equals(scratch, 0, remaining, input, next, input.length);
    }
    static boolean matches(Long2ObjectOpenHashMap<DataLayer> captured, LongFunction<DataLayer> lookup) {
        for (var it = captured.long2ObjectEntrySet().fastIterator(); it.hasNext();) {
            var e = it.next();
            var a = e.getValue(); var b = lookup.apply(e.getLongKey());
            if (a == null) { if (b != null && !b.isEmpty()) return false; }
            else if (b == null || a.isDefinitelyHomogenous() != b.isDefinitelyHomogenous()) return false;
            else if (a.isDefinitelyHomogenous()) { if (a.get(0,0,0) != b.get(0,0,0)) return false; }
            else if (!java.util.Arrays.equals(a.getData(), b.getData())) return false;
        }
        return true;
    }
    static void emit(long pos, int levels, Sink sink) {
        for (int d = 0; levels != 0; d++, levels >>>= 4) {
            int value = levels & 15;
            if (value != 0) sink.add(BlockPos.offset(pos, DIRECTIONS[d]), INCREASE[value][d]);
        }
    }

    static Long2ObjectOpenHashMap<DataLayer> snapshot(long[] pos, int count, LongFunction<DataLayer> lookup) {
        var centres = new LongOpenHashSet();
        var layers = new Long2ObjectOpenHashMap<DataLayer>();
        for (int i = 0; i < count; i++) {
            long section = SectionPos.blockToSection(pos[i]);
            if (!centres.add(section)) continue;
            capture(section, lookup, layers);
            for (var direction : DIRECTIONS) capture(SectionPos.offset(section, direction), lookup, layers);
        }
        return layers;
    }
    private static void capture(long key, LongFunction<DataLayer> lookup, Long2ObjectOpenHashMap<DataLayer> layers) {
        if (layers.containsKey(key)) return;
        DataLayer source = lookup.apply(key);
        layers.put(key, source == null || source.isEmpty() ? null : source.copy());
    }
    static void solve(Long2ObjectOpenHashMap<DataLayer> layers, long[] pos, int[] result, int from, int to) {
        for (int i = from; i < to; i++) {
            int packed = 0;
            for (var direction : DIRECTIONS) {
                long neighbour = BlockPos.offset(pos[i], direction);
                var layer = layers.get(SectionPos.blockToSection(neighbour));
                if (layer != null) {
                    int value = layer.get(BlockPos.getX(neighbour) & 15, BlockPos.getY(neighbour) & 15, BlockPos.getZ(neighbour) & 15);
                    packed |= value << (direction.ordinal() * 4);
                }
            }
            result[i] = packed;
        }
    }
}
