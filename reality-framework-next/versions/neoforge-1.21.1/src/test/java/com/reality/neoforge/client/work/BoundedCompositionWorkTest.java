package com.reality.neoforge.client.work;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(10)
class BoundedCompositionWorkTest {
    private static final class Commits implements Executor {
        final BlockingQueue<Runnable> pending = new LinkedBlockingQueue<>();
        @Override public void execute(Runnable command) { pending.add(command); }
        Runnable next() throws InterruptedException {
            var command = pending.poll(5, TimeUnit.SECONDS);
            assertNotNull(command, "Expected a queued commit");
            return command;
        }
    }
    private static void await(CountDownLatch latch) throws InterruptedException {
        assertTrue(latch.await(5, TimeUnit.SECONDS), "Timed out waiting for deterministic task boundary");
    }
    private static void joined(Thread thread) throws InterruptedException {
        assertNotNull(thread); thread.join(5000);
        assertFalse(thread.isAlive(), "Owned worker did not finish after close");
    }

    @Test void runsTwoComputationsButRetainsBothSlotsUntilCommitAndDoesNotKillOnReduction() throws Exception {
        var commits = new Commits(); var started = new CountDownLatch(2); var finish = new CountDownLatch(1);
        var interrupted = new AtomicInteger(); var applied = new AtomicInteger();
        try (var work = new BoundedCompositionWork<Integer>(2, 16, commits)) {
            Callable<Integer> compute = () -> {
                started.countDown();
                try { await(finish); } catch (InterruptedException error) { interrupted.incrementAndGet(); throw error; }
                return 7;
            };
            assertTrue(work.submit("a", 8, 2, compute, (value, error) -> { assertEquals(7, value); assertNull(error); applied.incrementAndGet(); }));
            assertTrue(work.submit("b", 8, 2, compute, (value, error) -> { assertEquals(7, value); assertNull(error); applied.incrementAndGet(); }));
            await(started);
            assertFalse(work.submit("c", 0, 1, () -> 1, (value, error) -> fail()));
            assertEquals(2, work.inFlight()); assertEquals(16, work.retainedBytes());
            finish.countDown();
            var first = commits.next(); var second = commits.next();
            assertFalse(work.submit("c", 0, 1, () -> 1, (value, error) -> fail()));
            first.run();
            assertEquals(1, work.inFlight()); assertEquals(8, work.retainedBytes());
            assertFalse(work.submit("c", 0, 1, () -> 1, (value, error) -> fail()));
            second.run();
            assertEquals(0, interrupted.get()); assertEquals(2, applied.get());
            assertTrue(work.submit("c", 1, 1, () -> 9, (value, error) -> applied.incrementAndGet()));
            commits.next().run(); assertEquals(3, applied.get());
        } finally { finish.countDown(); }
    }

    @Test void duplicateKeysAndTotalByteLimitIncludeResultsWaitingForCommit() throws Exception {
        var commits = new Commits();
        try (var work = new BoundedCompositionWork<Integer>(2, 16, commits)) {
            assertTrue(work.submit("a", 10, 2, () -> 1, (value, error) -> {
                assertEquals(2, work.inFlight()); assertEquals(16, work.retainedBytes());
                assertFalse(work.submit("a", 0, 2, () -> 0, (v, e) -> fail()));
            }));
            var first = commits.next();
            assertFalse(work.submit("a", 0, 2, () -> 0, (value, error) -> fail()));
            assertFalse(work.submit("b", 7, 2, () -> 0, (value, error) -> fail()));
            assertFalse(work.submit("overflow", Long.MAX_VALUE, 2, () -> 0, (value, error) -> fail()));
            assertTrue(work.submit("b", 6, 2, () -> 2, (value, error) -> {}));
            var second = commits.next();
            first.run(); second.run();
            assertEquals(0, work.retainedBytes()); assertEquals(0, work.inFlight());
            assertTrue(work.submit("a", 16, 2, () -> 3, (value, error) -> {}));
            var replacement = commits.next();
            first.run(); // A stale executor delivery must not release the replacement's key.
            assertEquals(16, work.retainedBytes()); assertEquals(1, work.inFlight());
            replacement.run();
        }
    }

    @Test void computeFailureIsDeliveredOnCommitExecutorAndQuotaIsReleasedAfterCallback() throws Exception {
        var commits = new Commits(); var expected = new IllegalStateException("compute");
        var owner = Thread.currentThread(); var count = new AtomicInteger();
        try (var work = new BoundedCompositionWork<Integer>(1, 16, commits)) {
            assertTrue(work.submit("a", 16, 1, () -> { throw expected; }, (value, error) -> {
                assertSame(owner, Thread.currentThread()); assertNull(value); assertSame(expected, error);
                assertEquals(1, work.inFlight()); assertEquals(16, work.retainedBytes()); count.incrementAndGet();
            }));
            assertEquals(0, count.get()); commits.next().run();
            assertEquals(1, count.get()); assertEquals(0, work.inFlight()); assertEquals(0, work.retainedBytes());
        }
    }

    @Test void rejectedCommitExecutorReleasesQuotaWithoutRunningCallback() throws Exception {
        var entered = new CountDownLatch(1); var reject = new CountDownLatch(1);
        var worker = new AtomicReference<Thread>();
        Executor rejection = command -> { entered.countDown(); try { await(reject); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } throw new RejectedExecutionException("test"); };
        try (var work = new BoundedCompositionWork<Integer>(1, 16, rejection)) {
            assertTrue(work.submit("a", 16, 1, () -> { worker.set(Thread.currentThread()); return 1; }, (value, error) -> fail()));
            await(entered); assertEquals(16, work.retainedBytes()); reject.countDown();
            work.close(); joined(worker.get());
            assertEquals(0, work.inFlight()); assertEquals(0, work.retainedBytes());
        } finally { reject.countDown(); }
    }

    @Test void callbackFailureStillReleasesAndDuplicateDeliveryDoesNotCommitTwice() throws Exception {
        var commits = new Commits(); var expected = new IllegalStateException("commit"); var calls = new AtomicInteger();
        try (var work = new BoundedCompositionWork<Integer>(1, 16, commits)) {
            assertTrue(work.submit("a", 16, 1, () -> 1, (value, error) -> { calls.incrementAndGet(); throw expected; }));
            var task = commits.next(); assertSame(expected, assertThrows(IllegalStateException.class, task::run));
            task.run(); assertEquals(1, calls.get()); assertEquals(0, work.inFlight()); assertEquals(0, work.retainedBytes());
        }
    }

    @Test void rejectedOwnedWorkerSubmissionRollsBackBothReservations() throws Exception {
        var commits = new Commits();
        try (var work = new BoundedCompositionWork<Integer>(1, 16, commits)) {
            // Exercise the actual executor rejection branch without a production
            // injection API or racing close against submission.
            var field = BoundedCompositionWork.class.getDeclaredField("workers");
            field.setAccessible(true);
            ((ThreadPoolExecutor) field.get(work)).shutdownNow();
            assertFalse(work.submit("a", 16, 1, () -> { fail(); return 0; }, (value, error) -> fail()));
            assertEquals(0, work.inFlight()); assertEquals(0, work.retainedBytes());
            assertTrue(commits.pending.isEmpty());
        }
    }

    @Test void closeBeforeQueuedCommitInvalidatesItAndNewInstanceIsIndependent() throws Exception {
        var oldCommits = new Commits(); var newCommits = new Commits(); var count = new AtomicInteger();
        var old = new BoundedCompositionWork<Integer>(1, 16, oldCommits);
        assertTrue(old.submit("same", 16, 1, () -> 1, (value, error) -> fail("Old result committed")));
        var late = oldCommits.next(); old.close(); old.close();
        assertEquals(1, old.inFlight()); assertEquals(16, old.retainedBytes());
        assertFalse(old.submit("new", 0, 1, () -> 1, (value, error) -> fail()));
        try (var fresh = new BoundedCompositionWork<Integer>(1, 16, newCommits)) {
            assertTrue(fresh.submit("same", 16, 1, () -> 2, (value, error) -> { assertEquals(2, value); count.incrementAndGet(); }));
            var current = newCommits.next(); late.run();
            assertEquals(0, old.inFlight()); assertEquals(0, old.retainedBytes());
            assertEquals(1, fresh.inFlight()); assertEquals(16, fresh.retainedBytes());
            current.run(); assertEquals(1, count.get());
        }
    }

    @Test void closeDoesNotWaitForInterruptedButUncooperativeComputeAndDiscardsItsResult() throws Exception {
        var commits = new Commits(); var started = new CountDownLatch(1); var interrupted = new CountDownLatch(1);
        var finish = new CountDownLatch(1); var computed = new CountDownLatch(1);
        var worker = new AtomicReference<Thread>();
        var work = new BoundedCompositionWork<Integer>(1, 16, commits);
        try {
            assertTrue(work.submit("a", 16, 1, () -> {
                worker.set(Thread.currentThread()); started.countDown();
                try { finish.await(); } catch (InterruptedException expected) { interrupted.countDown(); await(finish); }
                computed.countDown(); return 1;
            }, (value, error) -> fail("Closed result committed")));
            await(started); work.close(); await(interrupted);
            assertEquals(1, computed.getCount(), "close returned before computation was released");
            finish.countDown(); await(computed); joined(worker.get());
            assertTrue(commits.pending.isEmpty()); assertEquals(0, work.inFlight()); assertEquals(0, work.retainedBytes());
        } finally { finish.countDown(); work.close(); }
    }

    @Test void submitDoesNotRunComputeInlineAndZeroAllowanceDoesNotAllocate() throws Exception {
        var commits = new Commits(); var started = new CountDownLatch(1); var release = new CountDownLatch(1);
        var worker = new AtomicReference<Thread>(); var owner = Thread.currentThread();
        try (var work = new BoundedCompositionWork<Integer>(1, 16, commits)) {
            assertFalse(work.submit("paused", 16, 0, () -> { fail(); return 0; }, (value, error) -> fail()));
            assertEquals(0, work.inFlight()); assertEquals(0, work.retainedBytes());
            assertTrue(work.submit("a", 16, 99, () -> { worker.set(Thread.currentThread()); started.countDown(); await(release); return 1; }, (value, error) -> {}));
            await(started); assertNotSame(owner, worker.get()); assertTrue(worker.get().isDaemon());
            assertEquals(Thread.NORM_PRIORITY - 1, worker.get().getPriority());
            assertFalse(work.submit("b", 0, 99, () -> 0, (value, error) -> fail()));
            release.countDown(); commits.next().run();
        } finally { release.countDown(); }
    }

    @Test void concurrentSubmittersCannotOverbookSlotsOrBytes() throws Exception {
        var commits = new Commits(); var start = new CountDownLatch(1); var submitted = new CountDownLatch(8);
        var accepted = new AtomicInteger(); var failures = new ConcurrentLinkedQueue<Throwable>();
        try (var work = new BoundedCompositionWork<Integer>(2, 16, commits)) {
            for (int i = 0; i < 8; i++) {
                String key = "job-" + i;
                var thread = new Thread(() -> {
                    try { await(start); if (work.submit(key, 8, 2, () -> 1, (value, error) -> {})) accepted.incrementAndGet(); }
                    catch (Throwable error) { failures.add(error); }
                    finally { submitted.countDown(); }
                });
                thread.setDaemon(true); thread.start();
            }
            start.countDown(); await(submitted); assertTrue(failures.isEmpty(), failures.toString());
            assertEquals(2, accepted.get()); assertEquals(2, work.inFlight()); assertEquals(16, work.retainedBytes());
            commits.next().run(); commits.next().run(); assertEquals(0, work.inFlight());
        } finally { start.countDown(); }
    }

    @Test void validatesInputsWithoutReservingAnything() {
        var commits = new Commits();
        assertThrows(IllegalArgumentException.class, () -> new BoundedCompositionWork<>(0, 1, commits));
        assertThrows(IllegalArgumentException.class, () -> new BoundedCompositionWork<>(3, 1, commits));
        assertThrows(IllegalArgumentException.class, () -> new BoundedCompositionWork<>(1, 0, commits));
        assertThrows(NullPointerException.class, () -> new BoundedCompositionWork<>(1, 1, null));
        try (var work = new BoundedCompositionWork<Integer>(1, 16, commits)) {
            assertThrows(IllegalArgumentException.class, () -> work.submit("a", -1, 1, () -> 1, (value, error) -> {}));
            assertThrows(IllegalArgumentException.class, () -> work.submit("a", 0, -1, () -> 1, (value, error) -> {}));
            assertThrows(NullPointerException.class, () -> work.submit(null, 0, 1, () -> 1, (value, error) -> {}));
            assertThrows(NullPointerException.class, () -> work.submit("a", 0, 1, null, (value, error) -> {}));
            assertThrows(NullPointerException.class, () -> work.submit("a", 0, 1, () -> 1, null));
            assertEquals(0, work.inFlight()); assertEquals(0, work.retainedBytes());
        }
    }
}
