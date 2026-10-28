package com.reality.neoforge.network.item;

import com.reality.core.action.ActionDefinition;
import com.reality.core.action.ActionType;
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

class RealityItemNetworkSyncTest {

    @Test
    @DisplayName("ClientboundSyncRealityItemsPayload roundtrip network serialization")
    void testSyncRealityItemsPayloadRoundtrip() {
        RealityItemId chaliceId = RealityItemId.of("horror", "blood_chalice");
        TargetKey carrier = TargetKey.of("minecraft", "potion");

        RealityItemVisual defaultVisual = RealityItemVisual.of(
                "§4鲜血圣杯",
                List.of("§c暗红鲜血", "§7饮下将失去理智"),
                carrier
        );

        RealityItemBehavior defaultBehavior = RealityItemBehavior.consume(
                -20.0,
                List.of(ActionDefinition.potionBuff("minecraft:regeneration", 400, 1))
        );

        ComparisonCondition cond = new ComparisonCondition(
                VariableReference.observer(VariableId.of("reality", "san")),
                ComparisonOperator.LESS_THAN,
                30.0
        );

        RealityItemVisual lowSanVisual = RealityItemVisual.of(
                "§5旧日神之髓",
                List.of("§d肉体飞升"),
                TargetKey.of("minecraft", "experience_bottle")
        );

        RealityItemRule rule = RealityItemRule.of(10, cond, lowSanVisual, RealityItemBehavior.none());

        RealityItemDefinition chaliceDef = RealityItemDefinition.builder(chaliceId, carrier)
                .defaultVisual(defaultVisual)
                .defaultBehavior(defaultBehavior)
                .addRule(rule)
                .build();

        ClientboundSyncRealityItemsPayload original = new ClientboundSyncRealityItemsPayload(List.of(chaliceDef));

        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        ClientboundSyncRealityItemsPayload.STREAM_CODEC.encode(buf, original);

        ClientboundSyncRealityItemsPayload decoded = ClientboundSyncRealityItemsPayload.STREAM_CODEC.decode(buf);

        assertEquals(1, decoded.definitions().size());
        RealityItemDefinition decodedDef = decoded.definitions().get(0);

        assertEquals(chaliceId, decodedDef.id());
        assertEquals(carrier, decodedDef.defaultCarrier());
        assertEquals("§4鲜血圣杯", decodedDef.defaultVisual().displayName());
        assertEquals(2, decodedDef.defaultVisual().lore().size());
        assertEquals(carrier, decodedDef.defaultVisual().displayCarrier().get());

        assertEquals(RealityItemUseType.CONSUME, decodedDef.defaultBehavior().useType());
        assertEquals(-20.0, decodedDef.defaultBehavior().consumptionSanityDelta(), 0.001);
        assertEquals(1, decodedDef.defaultBehavior().onUseActions().size());
        assertEquals(ActionType.POTION_BUFF, decodedDef.defaultBehavior().onUseActions().get(0).type());

        assertEquals(1, decodedDef.rules().size());
        assertEquals(10, decodedDef.rules().get(0).priority());
        assertEquals("§5旧日神之髓", decodedDef.rules().get(0).visualOverride().get().displayName());
    }

    @Test
    @DisplayName("Empty definitions payload encodes and decodes safely")
    void testEmptyPayloadRoundtrip() {
        ClientboundSyncRealityItemsPayload original = new ClientboundSyncRealityItemsPayload(List.of());

        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        ClientboundSyncRealityItemsPayload.STREAM_CODEC.encode(buf, original);

        ClientboundSyncRealityItemsPayload decoded = ClientboundSyncRealityItemsPayload.STREAM_CODEC.decode(buf);

        assertTrue(decoded.definitions().isEmpty());
    }
}
