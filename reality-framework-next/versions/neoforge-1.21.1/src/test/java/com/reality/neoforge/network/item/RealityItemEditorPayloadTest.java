package com.reality.neoforge.network.item;

import com.reality.core.action.ActionDefinition;
import com.reality.core.id.VariableId;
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
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("ServerboundSaveRealityItemPayload Tests")
class RealityItemEditorPayloadTest {

    @Test
    @DisplayName("Payload encodes and decodes roundtrip with full definition and giveToPlayer = true")
    void testPayloadRoundtripGiveTrue() {
        RealityItemId itemId = RealityItemId.of("reality", "mystic_orb");
        TargetKey carrier = TargetKey.of("minecraft", "ender_pearl");

        RealityItemVisual visual = RealityItemVisual.of(
                "§6神秘宝珠",
                List.of("§7潜藏奥秘", "§a右键使用"),
                carrier
        );

        RealityItemBehavior behavior = RealityItemBehavior.consume(
                15.0,
                List.of(ActionDefinition.potionBuff("minecraft:speed", 300, 1))
        );

        ComparisonCondition condition = new ComparisonCondition(
                VariableReference.observer(VariableId.of("reality", "san")),
                ComparisonOperator.LESS_THAN,
                40.0
        );

        RealityItemVisual mutVisual = RealityItemVisual.of(
                "§4狂乱宝珠",
                List.of("§c理智崩塌！"),
                TargetKey.of("minecraft", "ender_eye")
        );

        RealityItemBehavior mutBehavior = RealityItemBehavior.placeBlock(
                TargetKey.of("minecraft", "crying_obsidian")
        );

        RealityItemRule rule = RealityItemRule.of(10, condition, mutVisual, mutBehavior);

        RealityItemDefinition def = RealityItemDefinition.builder(itemId, carrier)
                .defaultVisual(visual)
                .defaultBehavior(behavior)
                .addRule(rule)
                .build();

        ServerboundSaveRealityItemPayload original = new ServerboundSaveRealityItemPayload(def, true);

        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        ServerboundSaveRealityItemPayload.STREAM_CODEC.encode(buf, original);

        ServerboundSaveRealityItemPayload decoded = ServerboundSaveRealityItemPayload.STREAM_CODEC.decode(buf);

        assertNotNull(decoded);
        assertTrue(decoded.giveToPlayer());

        RealityItemDefinition decodedDef = decoded.definition();
        assertEquals(itemId, decodedDef.id());
        assertEquals(carrier, decodedDef.defaultCarrier());
        assertEquals("§6神秘宝珠", decodedDef.defaultVisual().displayName());
        assertEquals(2, decodedDef.defaultVisual().lore().size());
        assertEquals(carrier, decodedDef.defaultVisual().displayCarrier().orElse(null));

        assertEquals(RealityItemUseType.CONSUME, decodedDef.defaultBehavior().useType());
        assertEquals(15.0, decodedDef.defaultBehavior().consumptionSanityDelta(), 0.001);
        assertEquals(1, decodedDef.defaultBehavior().onUseActions().size());

        assertEquals(1, decodedDef.rules().size());
        RealityItemRule decodedRule = decodedDef.rules().get(0);
        assertEquals(10, decodedRule.priority());
        assertTrue(decodedRule.visualOverride().isPresent());
        assertEquals("§4狂乱宝珠", decodedRule.visualOverride().get().displayName());
        assertTrue(decodedRule.behaviorOverride().isPresent());
        assertEquals(RealityItemUseType.PLACE_BLOCK, decodedRule.behaviorOverride().get().useType());
        assertEquals(TargetKey.of("minecraft", "crying_obsidian"), decodedRule.behaviorOverride().get().placementBlock().orElse(null));
    }

    @Test
    @DisplayName("Payload encodes and decodes roundtrip with giveToPlayer = false and no mutation rules")
    void testPayloadRoundtripGiveFalseSimple() {
        RealityItemId itemId = RealityItemId.of("mod", "simple_totem");
        TargetKey carrier = TargetKey.of("minecraft", "totem_of_undying");

        RealityItemDefinition def = RealityItemDefinition.builder(itemId, carrier)
                .defaultVisual(RealityItemVisual.of("普通图腾", List.of(), carrier))
                .defaultBehavior(RealityItemBehavior.none())
                .build();

        ServerboundSaveRealityItemPayload original = new ServerboundSaveRealityItemPayload(def, false);

        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        ServerboundSaveRealityItemPayload.STREAM_CODEC.encode(buf, original);

        ServerboundSaveRealityItemPayload decoded = ServerboundSaveRealityItemPayload.STREAM_CODEC.decode(buf);

        assertNotNull(decoded);
        assertFalse(decoded.giveToPlayer());
        assertEquals(itemId, decoded.definition().id());
        assertTrue(decoded.definition().rules().isEmpty());
    }

    @Test
    @DisplayName("Payload encodes and decodes roundtrip with multi-stage generic numeric variables and actions")
    void testMultiStageGenericVariablePayloadRoundtrip() {
        RealityItemId itemId = RealityItemId.of("custom", "multi_stage_artifact");
        TargetKey carrier = TargetKey.of("minecraft", "amethyst_shard");

        RealityItemVisual defaultVisual = RealityItemVisual.of("始源符文", List.of("§7静静流淌的光辉"), carrier);
        RealityItemBehavior defaultBehavior = RealityItemBehavior.consume(0.0, List.of(
                ActionDefinition.addVariable(VariableId.of("custom", "mana"), 25.0)
        ));

        // Stage 1: fear >= 50.0 -> stage 1
        ComparisonCondition cond1 = new ComparisonCondition(
                VariableReference.observer(VariableId.of("horror", "fear")),
                ComparisonOperator.GREATER_THAN_OR_EQUAL,
                50.0
        );
        RealityItemRule rule1 = RealityItemRule.of(
                100,
                cond1,
                RealityItemVisual.of("战栗符文", List.of("§e恐惧侵蚀符文表面"), TargetKey.of("minecraft", "quartz")),
                RealityItemBehavior.consume(0.0, List.of(ActionDefinition.addVariable(VariableId.of("horror", "fear"), -10.0)))
        );

        // Stage 2: corruption >= 75.0 -> stage 2
        ComparisonCondition cond2 = new ComparisonCondition(
                VariableReference.observer(VariableId.of("world", "corruption")),
                ComparisonOperator.GREATER_THAN_OR_EQUAL,
                75.0
        );
        RealityItemRule rule2 = RealityItemRule.of(
                200,
                cond2,
                RealityItemVisual.of("腐化符文", List.of("§c被深渊异化的符文"), TargetKey.of("minecraft", "echo_shard")),
                RealityItemBehavior.placeBlock(TargetKey.of("minecraft", "crying_obsidian"))
        );

        // Stage 3: san <= 10.0 -> stage 3
        ComparisonCondition cond3 = new ComparisonCondition(
                VariableReference.observer(VariableId.of("reality", "san")),
                ComparisonOperator.LESS_THAN_OR_EQUAL,
                10.0
        );
        RealityItemRule rule3 = RealityItemRule.of(
                300,
                cond3,
                RealityItemVisual.of("深渊噬魂符文", List.of("§4理智彻底崩溃！"), TargetKey.of("minecraft", "wither_rose")),
                RealityItemBehavior.none()
        );

        RealityItemDefinition def = RealityItemDefinition.builder(itemId, carrier)
                .defaultVisual(defaultVisual)
                .defaultBehavior(defaultBehavior)
                .addRule(rule1)
                .addRule(rule2)
                .addRule(rule3)
                .build();

        ServerboundSaveRealityItemPayload original = new ServerboundSaveRealityItemPayload(def, true);

        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        ServerboundSaveRealityItemPayload.STREAM_CODEC.encode(buf, original);

        ServerboundSaveRealityItemPayload decoded = ServerboundSaveRealityItemPayload.STREAM_CODEC.decode(buf);

        assertNotNull(decoded);
        assertEquals(3, decoded.definition().rules().size());

        // Sorted by priority descending: rule3 (300) > rule2 (200) > rule1 (100)
        RealityItemRule r1 = decoded.definition().rules().get(0);
        assertEquals(300, r1.priority());
        assertEquals("深渊噬魂符文", r1.visualOverride().get().displayName());
        assertEquals(RealityItemUseType.NONE, r1.behaviorOverride().get().useType());

        RealityItemRule r2 = decoded.definition().rules().get(1);
        assertEquals(200, r2.priority());
        assertEquals("腐化符文", r2.visualOverride().get().displayName());
        assertEquals(RealityItemUseType.PLACE_BLOCK, r2.behaviorOverride().get().useType());
        assertEquals(TargetKey.of("minecraft", "crying_obsidian"), r2.behaviorOverride().get().placementBlock().get());

        RealityItemRule r3 = decoded.definition().rules().get(2);
        assertEquals(100, r3.priority());
        assertEquals("战栗符文", r3.visualOverride().get().displayName());
        assertEquals(RealityItemUseType.CONSUME, r3.behaviorOverride().get().useType());
    }

    @Test
    @DisplayName("Payload constructor rejects null definition")
    void testNullDefinitionRejection() {
        assertThrows(NullPointerException.class, () -> new ServerboundSaveRealityItemPayload(null, true));
    }

    @Test
    @DisplayName("Payload TYPE has correct resource location")
    void testPayloadType() {
        assertEquals("reality", ServerboundSaveRealityItemPayload.TYPE.id().getNamespace());
        assertEquals("save_reality_item", ServerboundSaveRealityItemPayload.TYPE.id().getPath());
    }
}
