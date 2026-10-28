package com.reality.common.creator.rule;

import com.reality.common.creator.authoring.ExternalRuleCompiler;
import com.reality.common.creator.authoring.ExternalRuleCompilerTest;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.trigger.CanvasRegion;
import com.reality.core.creator.trigger.CanvasTriggerMounts;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class ExternalRuleDelayRuntimeTest {
    @TempDir Path directory;

    private static ExternalRule rule(CanvasTriggerMounts mounts) {
        var base = ExternalRuleCompiler.compile(ExternalRuleCompilerTest.document(), "daily").rule();
        String event = mounts.spatialTransition() ? mounts.range().mode().equals("enter") ? "enter_range" : "leave_range" : "eat";
        return new ExternalRule(base.id(), base.name(), true, event, 20, "*", "event", base.program(), mounts, null, 1);
    }

    private static CanvasTriggerMounts mounts(String mode, String exit, boolean window) {
        var region = new CanvasRegion("actor", "sphere", "fixed", "minecraft:overworld", 0, 0, 0, 0, 0, 0, 0, 0, 0, 10);
        return new CanvasTriggerMounts(mode == null ? null : new CanvasTriggerMounts.Range(true, mode, region),
                new CanvasTriggerMounts.Timer(true, "delay", "tick", 5, exit),
                window ? new CanvasTriggerMounts.Window(true, 100, 200) : null);
    }

    @Test void waitingRestoresBeforeFirstActionAndDoesNotRewriteEverySample() throws Exception {
        var rule = rule(mounts(null, "continue", true));var player = UUID.randomUUID();
        var store = new ExternalRuleDelayStore(directory);var runtime = new ExternalRuleDelayRuntime(store);
        assertFalse(runtime.accept(rule, player, false, 1, 150, () -> fail("idle must not read values"), () -> null));
        assertFalse(Files.exists(directory.resolve("creator-rule-delays.json")));
        assertFalse(runtime.accept(rule, player, true, 10, 150, () -> true, () -> null));
        var file = directory.resolve("creator-rule-delays.json");var original = Files.readString(file);var modified = Files.getLastModifiedTime(file);
        runtime = new ExternalRuleDelayRuntime(new ExternalRuleDelayStore(directory));
        // The saved wait wins over a fresh action and does not recheck prefix/window.
        assertFalse(runtime.accept(rule, player, true, 12, 900, () -> fail("accepted prefix"), () -> null));
        assertFalse(runtime.accept(rule, player, false, 14, 900, () -> fail("accepted prefix"), () -> null));
        assertEquals(original, Files.readString(file));assertEquals(modified, Files.getLastModifiedTime(file));
        assertTrue(runtime.accept(rule, player, false, 15, 900, () -> fail("accepted prefix"), () -> null));
        var calls = new AtomicInteger();assertTrue(runtime.finish(rule, List.of(player), 15, calls::incrementAndGet));
        assertEquals(1, calls.get());assertTrue(new ExternalRuleDelayStore(directory).catalog().entries().isEmpty());
        assertFalse(runtime.accept(rule, player, true, 15, 150, () -> true, () -> null));
        assertTrue(new ExternalRuleDelayStore(directory).catalog().entries().isEmpty());
    }

    @Test void loginNeverManufacturesEntryAndLeaveCancellationKeepsItsOppositeSide() throws Exception {
        var player = UUID.randomUUID();var store = new ExternalRuleDelayStore(directory);var runtime = new ExternalRuleDelayRuntime(store);
        var leave = rule(mounts("leave", "cancel", false));
        assertFalse(runtime.accept(leave, player, true, 1, 0, () -> true, () -> true));
        assertFalse(runtime.accept(leave, player, true, 2, 0, () -> true, () -> false));
        assertEquals(7, store.find(leave.id(), 1, player).orElseThrow().due());
        runtime.forgetPlayer(player);
        assertFalse(runtime.accept(leave, player, true, 4, 0, () -> fail("accepted prefix"), () -> false));
        assertTrue(store.find(leave.id(), 1, player).isPresent());
        assertFalse(runtime.accept(leave, player, true, 5, 0, () -> fail("accepted prefix"), () -> true));
        assertTrue(store.find(leave.id(), 1, player).isEmpty());
        var enter = rule(mounts("enter", "continue", false)).generation(2);
        runtime.forgetPlayer(player);
        assertFalse(runtime.accept(enter, player, true, 6, 0, () -> true, () -> true));
        assertTrue(store.find(enter.id(), 2, player).isEmpty());
    }

    @Test void batchKeepsPlayersTogetherAndSupportsTheWorldWithoutInventingAnActor() throws Exception {
        var rule = rule(mounts(null, "continue", false));var a = UUID.randomUUID();var b = UUID.randomUUID();
        var world = new ExternalRule(UUID.randomUUID(), "world", true, "day", 20, "*", "world", rule.program(), rule.mounts(), null, 1);
        var store = new ExternalRuleDelayStore(directory);var runtime = new ExternalRuleDelayRuntime(store);
        for (var player : List.of(a, b)) assertFalse(runtime.accept(rule, player, true, 10, 0, () -> true, () -> null));
        assertFalse(runtime.accept(world, null, true, 10, 0, () -> true, () -> null));
        for (var player : List.of(a, b)) assertTrue(runtime.accept(rule, player, false, 15, 0, () -> false, () -> null));
        assertTrue(runtime.accept(world, null, false, 15, 0, () -> false, () -> null));
        var calls = new AtomicInteger();
        assertTrue(runtime.finish(rule, List.of(a, b), 15, () -> {
            assertEquals("EXECUTING", store.find(rule.id(), 1, a).orElseThrow().status());
            assertEquals("EXECUTING", store.find(rule.id(), 1, b).orElseThrow().status());
            assertEquals("WAITING", store.find(world.id(), 1, null).orElseThrow().status());
            calls.incrementAndGet();
        }));
        assertEquals(1, calls.get());
        assertTrue(runtime.finish(world, Collections.singletonList(null), 15, calls::incrementAndGet));
        assertEquals(2, calls.get());assertTrue(store.catalog().entries().isEmpty());
    }

    @Test void definitePlanningFailureConsumesThisAttemptWithoutAddingANewCooldown() throws Exception {
        var rule = rule(mounts(null, "continue", false));var player = UUID.randomUUID();
        var store = new ExternalRuleDelayStore(directory);var runtime = new ExternalRuleDelayRuntime(store);
        runtime.accept(rule, player, true, 1, 0, () -> true, () -> null);
        assertTrue(runtime.accept(rule, player, false, 6, 0, () -> false, () -> null));
        assertThrows(IllegalArgumentException.class, () -> runtime.finish(rule, List.of(player), 6, () -> {throw new IllegalArgumentException("world output conflict");}));
        assertTrue(store.catalog().entries().isEmpty());
        assertFalse(runtime.accept(rule, player, true, 7, 0, () -> true, () -> null));
        assertEquals(12, store.find(rule.id(), 1, player).orElseThrow().due());
    }

    @Test void uncertainEffectsNeverReplayAfterLogoutOrReload() throws Exception {
        var rule = rule(mounts(null, "continue", false));var player = UUID.randomUUID();
        var runtime = new ExternalRuleDelayRuntime(new ExternalRuleDelayStore(directory));
        runtime.accept(rule, player, true, 1, 0, () -> true, () -> null);
        assertTrue(runtime.accept(rule, player, false, 6, 0, () -> false, () -> null));
        var uncertain = new IllegalStateException("effect rollback failed");uncertain.addSuppressed(new IllegalStateException("native callback"));
        assertThrows(IllegalStateException.class, () -> runtime.finish(rule, List.of(player), 6, () -> {throw uncertain;}));
        runtime.forgetPlayer(player);
        var restored = new ExternalRuleDelayRuntime(new ExternalRuleDelayStore(directory));
        assertThrows(ExternalRuleDelayRuntime.UncertainWaitException.class,
                () -> restored.accept(rule, player, true, 50, 0, () -> fail("blocked wait"), () -> null));
        assertFalse(restored.accept(rule, player, true, 50, 0, () -> fail("blocked wait"), () -> null));
        assertFalse(restored.finish(rule, List.of(player), 50, () -> fail("no replay")));
        assertFalse(restored.accept(rule.generation(2), player, true, 51, 0, () -> true, () -> null));
        assertEquals(56, new ExternalRuleDelayStore(directory).find(rule.id(), 2, player).orElseThrow().due());
    }

    @Test void readOnlyRestoreKeepsStaleRowsInactiveAndExplicitCancelPersists() throws Exception {
        var rule = rule(mounts(null, "continue", false));var player = UUID.randomUUID();
        var store = new ExternalRuleDelayStore(directory);var runtime = new ExternalRuleDelayRuntime(store);
        runtime.accept(rule, player, true, 10, 0, () -> true, () -> null);
        var file = directory.resolve("creator-rule-delays.json");var bytes = Files.readString(file);
        runtime.retainRules(Map.of(rule.id(), rule.generation(2)), false);
        assertEquals(bytes, Files.readString(file));
        assertFalse(runtime.accept(rule.generation(2), player, false, 15, 0, () -> fail("old generation cannot run"), () -> null));
        runtime.cancel(rule, player, 15);assertTrue(new ExternalRuleDelayStore(directory).catalog().entries().isEmpty());
    }

    @Test void failedCancellationCannotReviveOnReentryOrLogout() throws Exception {
        var writes = new AtomicInteger();
        var store = new ExternalRuleDelayStore(directory, (from, to) -> {
            if (writes.incrementAndGet() == 2) throw new java.io.IOException("cancel save failed");
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        });
        var rule = rule(mounts("inside", "cancel", false));var player = UUID.randomUUID();
        var runtime = new ExternalRuleDelayRuntime(store);
        runtime.accept(rule, player, true, 1, 0, () -> true, () -> true);
        assertThrows(ExternalRuleDelayRuntime.UncertainWaitException.class,
                () -> runtime.accept(rule, player, false, 2, 0, () -> false, () -> false));
        runtime.forgetPlayer(player);
        assertFalse(runtime.accept(rule, player, true, 7, 0, () -> true, () -> true));
        assertFalse(runtime.finish(rule, List.of(player), 7, () -> fail("cancelled wait must not revive")));
        assertFalse(runtime.accept(rule, player, true, 22, 0, () -> fail("finish cancellation first"), () -> true));
        assertTrue(new ExternalRuleDelayStore(directory).catalog().entries().isEmpty());
        assertFalse(runtime.accept(rule, player, true, 23, 0, () -> true, () -> true));
        assertEquals(28, store.find(rule.id(), 1, player).orElseThrow().due());
    }

    @Test void executionSaveBackoffStillRemembersRangeAndDimensionCancellation() throws Exception {
        var writes = new AtomicInteger();
        var store = new ExternalRuleDelayStore(directory, (from, to) -> {
            if (writes.incrementAndGet() == 2) throw new java.io.IOException("executing marker save failed");
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        });
        var rule = rule(mounts("inside", "cancel", false));var player = UUID.randomUUID();
        var runtime = new ExternalRuleDelayRuntime(store);
        runtime.accept(rule, player, true, 1, 0, () -> true, () -> true);
        assertTrue(runtime.accept(rule, player, false, 6, 0, () -> false, () -> true));
        assertThrows(java.io.IOException.class, () -> runtime.finish(rule, List.of(player), 6, () -> fail("save must precede effects")));
        assertFalse(runtime.accept(rule, player, false, 7, 0, () -> false, () -> false));
        runtime.cancel(rule, player, 8);runtime.forgetPlayer(player);
        assertFalse(runtime.accept(rule, player, true, 9, 0, () -> true, () -> true));
        assertFalse(runtime.finish(rule, List.of(player), 9, () -> fail("a remembered cancellation stays blocked")));
        assertFalse(runtime.accept(rule, player, false, 26, 0, () -> false, () -> true));
        assertTrue(store.catalog().entries().isEmpty());
    }
}
