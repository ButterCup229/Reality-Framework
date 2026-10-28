package com.reality.neoforge.network;

import com.reality.common.reality.resolve.BlockVisualResolver;
import com.reality.core.id.VariableId;
import com.reality.core.rule.condition.ComparisonCondition;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.rule.id.RuleId;
import com.reality.core.rule.model.RuleDefinition;
import com.reality.core.rule.model.RulePropertyValue;
import com.reality.core.rule.model.RuleSet;
import com.reality.core.rule.model.TargetKey;
import com.reality.core.rule.model.TargetSelector;
import com.reality.core.rule.model.VariableReference;
import com.reality.neoforge.network.rules.ClientboundSyncPublishedRulesPayload;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class PublishedRulesNetworkPayloadTest {

    @Test
    @DisplayName("ClientboundSyncPublishedRulesPayload roundtrip serialization")
    void testPublishedRulesPayloadRoundtrip() {
        RuleDefinition rule = new RuleDefinition(
                RuleId.of("reality", "grass_sanity_rule"),
                "Grass Visual Rule",
                "Description",
                TargetSelector.type(TargetKey.of("minecraft", "grass_block")),
                100,
                0,
                1,
                0,
                true,
                new ComparisonCondition(
                        VariableReference.observer(VariableId.of("reality", "san")),
                        ComparisonOperator.LESS_THAN,
                        50.0
                ),
                Map.of(BlockVisualResolver.VISUAL_BLOCK_PROPERTY, RulePropertyValue.text("minecraft:dirt")),
                List.of()
        );

        RuleSet ruleSet = new RuleSet(42, 123456789L, "Test published set", List.of(rule));
        ClientboundSyncPublishedRulesPayload original = ClientboundSyncPublishedRulesPayload.of(ruleSet);

        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        ClientboundSyncPublishedRulesPayload.STREAM_CODEC.encode(buf, original);
        ClientboundSyncPublishedRulesPayload decoded = ClientboundSyncPublishedRulesPayload.STREAM_CODEC.decode(buf);

        assertEquals(original.version(), decoded.version());
        assertEquals(original.publishedTimestamp(), decoded.publishedTimestamp());
        assertEquals(original.description(), decoded.description());
        assertEquals(1, decoded.rules().size());

        RuleDefinition decodedRule = decoded.rules().get(0);
        assertEquals(rule.id(), decodedRule.id());
        assertEquals(rule.displayName(), decodedRule.displayName());
        assertTrue(decodedRule.propertyOverrides().containsKey(BlockVisualResolver.VISUAL_BLOCK_PROPERTY));
        assertEquals("minecraft:dirt",
                ((RulePropertyValue.Text) decodedRule.propertyOverrides().get(BlockVisualResolver.VISUAL_BLOCK_PROPERTY)).value());
    }
}
