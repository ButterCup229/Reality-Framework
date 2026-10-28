package com.reality.common.realityitem;

import com.google.gson.JsonObject;
import com.reality.core.action.ActionDefinition;
import com.reality.core.action.ActionType;
import com.reality.core.realityitem.RealityItemBehavior;
import com.reality.core.realityitem.RealityItemDefinition;
import com.reality.core.realityitem.RealityItemId;
import com.reality.core.realityitem.RealityItemRule;
import com.reality.core.realityitem.RealityItemUseType;
import com.reality.core.realityitem.RealityItemVisual;
import com.reality.core.rule.condition.ComparisonCondition;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.rule.model.TargetKey;
import com.reality.core.rule.model.VariableReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CustomRealityItemJsonTest {

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("Serialization and deserialization roundtrip preserves all fields")
    void testRoundTripSerialization() {
        RealityItemId id = RealityItemId.of("horror", "blood_chalice");
        TargetKey carrier = TargetKey.of("minecraft", "potion");

        RealityItemVisual defaultVisual = RealityItemVisual.of(
                "§4鲜血圣杯",
                List.of("§c充满古老力量的圣杯", "§7饮下将失去理智"),
                carrier
        );

        RealityItemBehavior defaultBehavior = RealityItemBehavior.consume(
                -20.0,
                List.of(
                        ActionDefinition.potionBuff("minecraft:regeneration", 400, 1),
                        ActionDefinition.heal(6.0)
                )
        );

        ComparisonCondition cond = new ComparisonCondition(
                VariableReference.observer(com.reality.core.id.VariableId.of("reality", "san")),
                ComparisonOperator.LESS_THAN,
                30.0
        );

        RealityItemVisual lowSanVisual = RealityItemVisual.of(
                "§5旧日神之髓",
                List.of("§d古神之血在沸腾"),
                TargetKey.of("minecraft", "netherrack")
        );

        RealityItemBehavior lowSanBehavior = RealityItemBehavior.placeBlock(TargetKey.of("minecraft", "netherrack"));

        RealityItemRule rule = RealityItemRule.of(10, cond, lowSanVisual, lowSanBehavior);

        RealityItemDefinition original = RealityItemDefinition.builder(id, carrier)
                .defaultVisual(defaultVisual)
                .defaultBehavior(defaultBehavior)
                .addRule(rule)
                .build();

        JsonObject json = JsonRealityItemStore.serialize(original);
        RealityItemDefinition deserialized = JsonRealityItemStore.deserialize(json);

        assertEquals(original.id(), deserialized.id());
        assertEquals(original.defaultCarrier(), deserialized.defaultCarrier());
        assertEquals(original.defaultVisual().displayName(), deserialized.defaultVisual().displayName());
        assertEquals(original.defaultVisual().lore(), deserialized.defaultVisual().lore());
        assertEquals(original.defaultVisual().displayCarrier(), deserialized.defaultVisual().displayCarrier());

        assertEquals(original.defaultBehavior().useType(), deserialized.defaultBehavior().useType());
        assertEquals(original.defaultBehavior().consumptionSanityDelta(), deserialized.defaultBehavior().consumptionSanityDelta(), 0.001);
        assertEquals(2, deserialized.defaultBehavior().onUseActions().size());
        assertEquals(ActionType.POTION_BUFF, deserialized.defaultBehavior().onUseActions().get(0).type());
        assertEquals("minecraft:regeneration", deserialized.defaultBehavior().onUseActions().get(0).key());
        assertEquals(400.0, deserialized.defaultBehavior().onUseActions().get(0).numberValue(), 0.001);
        assertEquals("1", deserialized.defaultBehavior().onUseActions().get(0).textValue());

        assertEquals(1, deserialized.rules().size());
        RealityItemRule deserializedRule = deserialized.rules().get(0);
        assertEquals(10, deserializedRule.priority());
        assertTrue(deserializedRule.visualOverride().isPresent());
        assertEquals("§5旧日神之髓", deserializedRule.visualOverride().get().displayName());
        assertTrue(deserializedRule.behaviorOverride().isPresent());
        assertEquals(RealityItemUseType.PLACE_BLOCK, deserializedRule.behaviorOverride().get().useType());
        assertEquals(TargetKey.of("minecraft", "netherrack"), deserializedRule.behaviorOverride().get().placementBlock().get());
    }

    @Test
    @DisplayName("Empty directory stays empty and initialization preserves user items")
    void testInitializeDoesNotGenerateTemplates() throws IOException {
        Path itemsDir = tempDir.resolve("items");
        JsonRealityItemStore store = new JsonRealityItemStore(itemsDir);

        store.initialize();

        List<RealityItemDefinition> loaded = store.loadAll();
        assertTrue(Files.isDirectory(itemsDir));
        assertTrue(loaded.isEmpty(), "Deleted legacy examples must not regenerate");
        var item=RealityItemDefinition.builder(RealityItemId.of("test", "user_item"),TargetKey.of("minecraft", "diamond")).build();
        store.save(item);
        store.initialize();
        loaded=store.loadAll();
        assertEquals(1,loaded.size());
        assertEquals(item.id(),loaded.getFirst().id());
    }

    @Test
    @DisplayName("Defensive loading skips corrupted JSON files without failing")
    void testCorruptedFileResilience() throws IOException {
        Path itemsDir = tempDir.resolve("items_resilience");
        JsonRealityItemStore store = new JsonRealityItemStore(itemsDir);
        Files.createDirectories(itemsDir);

        // Valid item
        RealityItemDefinition validDef = RealityItemDefinition.builder(
                RealityItemId.of("test", "valid_item"),
                TargetKey.of("minecraft", "diamond")
        ).build();
        store.save(validDef);

        // Corrupted JSON file
        Files.writeString(itemsDir.resolve("corrupted.json"), "{ invalid json content ... !!! ");

        List<RealityItemDefinition> loaded = store.loadAll();
        assertEquals(1, loaded.size());
        assertEquals("valid_item", loaded.get(0).id().path());
    }

    @Test
    @DisplayName("Registry resetToDefaultSeeds and registerAll works seamlessly")
    void testRegistryResetAndRegisterAll() {
        DefaultRealityItemRegistry registry = new DefaultRealityItemRegistry();
        assertTrue(registry.has(RealityItemId.of("reality", "eldritch_flesh")));

        // Clear
        registry.clear();
        assertEquals(0, registry.all().size());

        // Reset
        registry.resetToDefaultSeeds();
        assertTrue(registry.has(RealityItemId.of("reality", "eldritch_flesh")));

        // Register custom
        RealityItemDefinition custom = RealityItemDefinition.builder(
                RealityItemId.of("custom", "orb"),
                TargetKey.of("minecraft", "ender_pearl")
        ).build();
        registry.registerAll(List.of(custom));
        assertTrue(registry.has(RealityItemId.of("custom", "orb")));
    }
}
