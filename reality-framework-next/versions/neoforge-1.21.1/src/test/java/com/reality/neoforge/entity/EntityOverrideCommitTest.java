package com.reality.neoforge.entity;

import com.reality.common.creator.content.EntityInstanceOverrideStore;
import com.reality.core.creator.trigger.CanvasItemProgram;
import com.reality.core.creator.content.EntityBlueprint;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class EntityOverrideCommitTest {
    @TempDir Path data;

    private static EntityBlueprint definition(UUID template, String name, String appearance) {
        var root = new UUID(0, 1);
        var canvas = new CanvasItemProgram(List.of(new CanvasItemProgram.Node(root, "主体", appearance,
                null, true, List.of(), 0, List.of())));
        return new EntityBlueprint(template, name, appearance, canvas,
                Map.of(root, EntityBlueprint.Properties.defaults()), Map.of());
    }

    @Test void committedOverrideReturnsSuccessWithWarningWhenRefreshFails() throws Exception {
        var template = definition(UUID.randomUUID(), "共享模板", "minecraft:pig");
        var privateBody = definition(template.id(), "独立生物", "minecraft:cow");
        var locator = new EntityInstanceOverrideStore.Locator(UUID.randomUUID(), template.id());
        var store = new EntityInstanceOverrideStore(data);
        var persisted = store.replace(locator, 0, privateBody);
        var receipt = new BlueprintEntityOverrides.Snapshot(locator, "minecraft:overworld", persisted.revision(),
                BlueprintEntityOverrides.fingerprint(privateBody), "override", template, privateBody);
        var diagnostics = new AtomicInteger();
        var returned = BlueprintEntityOverrides.refreshCommitted(receipt,
                () -> { throw new IllegalStateException("simulated projection failure"); }, error -> diagnostics.incrementAndGet());
        assertEquals(1, diagnostics.get());
        assertFalse(returned.warning().isBlank());
        assertEquals(receipt.locator(), returned.locator());
        assertEquals(receipt.dimension(), returned.dimension());
        assertEquals(receipt.revision(), returned.revision());
        assertEquals(receipt.effectiveHash(), returned.effectiveHash());
        assertEquals(receipt.effective(), returned.effective());
        assertEquals(1, store.writes());
        assertEquals(privateBody, new EntityInstanceOverrideStore(data).find(locator).orElseThrow().definition());
    }

    @Test void diagnosticFailureCannotTurnACommittedConfigurationIntoARejectedWrite() {
        var definition = definition(UUID.randomUUID(), "独立生物", "minecraft:pig");
        var receipt = new BlueprintEntityOverrides.Snapshot(new EntityInstanceOverrideStore.Locator(UUID.randomUUID(), definition.id()),
                "minecraft:the_nether", 3, BlueprintEntityOverrides.fingerprint(definition), "override", definition, definition);
        var failure = new IllegalStateException("refresh unavailable");
        var result = BlueprintEntityOverrides.refreshCommitted(receipt, () -> { throw failure; }, error -> { throw error; });
        assertEquals(3, result.revision());
        assertFalse(result.warning().isBlank());
        assertSame(receipt, BlueprintEntityOverrides.refreshCommitted(receipt, () -> {}, error -> fail("unexpected diagnostic")));
    }

    @Test void sameTemplateBodiesResolveTheirOwnOverridesAndUneditedCopiesInherit() throws Exception {
        var template = definition(UUID.randomUUID(), "共享", "minecraft:pig");
        var a = definition(template.id(), "A", "minecraft:cow");
        var b = definition(template.id(), "B", "minecraft:sheep");
        var first = new EntityInstanceOverrideStore.Locator(UUID.randomUUID(), template.id());
        var second = new EntityInstanceOverrideStore.Locator(UUID.randomUUID(), template.id());
        var store = new EntityInstanceOverrideStore(data);
        store.replace(first, 0, a); store.replace(second, 0, b);
        var lookups = new AtomicInteger();
        java.util.function.Supplier<Optional<EntityBlueprint>> inherited = () -> { lookups.incrementAndGet(); return Optional.of(template); };
        assertSame(a, BlueprintEntityOverrides.resolveStored(store, first.instance(), template.id(), inherited).orElseThrow());
        assertSame(b, BlueprintEntityOverrides.resolveStored(store, second.instance(), template.id(), inherited).orElseThrow());
        assertEquals(0, lookups.get());
        assertSame(template, BlueprintEntityOverrides.resolveStored(store, UUID.randomUUID(), template.id(), inherited).orElseThrow());
        assertEquals(1, lookups.get());
    }

    @Test void unavailableStoreAndIdentityMismatchNeverSilentlyUseTheTemplate() throws Exception {
        var template = definition(UUID.randomUUID(), "共享", "minecraft:pig");
        var target = new EntityInstanceOverrideStore.Locator(UUID.randomUUID(), template.id());
        var lookups = new AtomicInteger();
        java.util.function.Supplier<Optional<EntityBlueprint>> inherited = () -> { lookups.incrementAndGet(); return Optional.of(template); };
        assertTrue(BlueprintEntityOverrides.resolveStored(null, target.instance(), target.template(), inherited).isEmpty());
        var store = new EntityInstanceOverrideStore(data); store.replace(target, 0, template);
        assertThrows(IllegalStateException.class, () -> BlueprintEntityOverrides.resolveStored(store, target.instance(), UUID.randomUUID(), inherited));
        assertEquals(0, lookups.get());
    }

    @Test void restoredInstanceFollowsCurrentTemplateWithoutReplacingItsNativeIdentity() throws Exception {
        var oldTemplate = definition(UUID.randomUUID(), "旧共享", "minecraft:pig");
        var privateBody = definition(oldTemplate.id(), "独立", "minecraft:cow");
        var newTemplate = definition(oldTemplate.id(), "新共享", "minecraft:sheep");
        var target = new EntityInstanceOverrideStore.Locator(UUID.randomUUID(), oldTemplate.id());
        var store = new EntityInstanceOverrideStore(data); store.replace(target, 0, privateBody);
        assertSame(privateBody, BlueprintEntityOverrides.resolveStored(store, target.instance(), target.template(), () -> Optional.of(newTemplate)).orElseThrow());
        store.replace(target, 1, null);
        var restarted = new EntityInstanceOverrideStore(data);
        assertEquals(2, restarted.revision(target));
        assertSame(newTemplate, BlueprintEntityOverrides.resolveStored(restarted, target.instance(), target.template(), () -> Optional.of(newTemplate)).orElseThrow());
        assertEquals(target, restarted.find(target).orElseThrow().locator());
    }

    @Test void durableResolutionWorksWithoutLoadedBodyOrTemplateForAnAlreadyDestroyedSource() throws Exception {
        var body = definition(UUID.randomUUID(), "原生物", "minecraft:cow");
        var target = new EntityInstanceOverrideStore.Locator(UUID.randomUUID(), body.id());
        var store = new EntityInstanceOverrideStore(data); store.replace(target, 0, body);
        // The deferred consumer supplies its persisted native UUID and blueprint, not a newly
        // spawned body or the currently loaded dimension. No entity/chunk lookup is needed.
        assertSame(body, BlueprintEntityOverrides.resolveStored(store, target.instance(), target.template(), Optional::empty).orElseThrow());
        assertTrue(BlueprintEntityOverrides.resolveStored(store, UUID.randomUUID(), target.template(), Optional::empty).isEmpty());
    }

    @Test void effectiveHashDetectsTemplateAndPrivateVisualEditsDespiteSharedTemplateId() {
        var template = definition(UUID.randomUUID(), "原版", "minecraft:pig");
        var edited = definition(template.id(), "原版", "minecraft:cow");
        assertEquals(BlueprintEntityOverrides.fingerprint(template), BlueprintEntityOverrides.fingerprint(template));
        assertNotEquals(BlueprintEntityOverrides.fingerprint(template), BlueprintEntityOverrides.fingerprint(edited));
    }
}
