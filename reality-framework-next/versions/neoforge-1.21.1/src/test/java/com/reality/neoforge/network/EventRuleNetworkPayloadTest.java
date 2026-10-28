package com.reality.neoforge.network;

import com.reality.core.action.ActionDefinition;
import com.reality.core.action.ActionType;
import com.reality.core.event.EventActionRule;
import com.reality.core.event.EventType;
import com.reality.core.event.TimeSource;
import com.reality.core.rule.condition.ComparisonCondition;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.rule.model.VariableReference;
import com.reality.core.selector.TargetSelectorDefinition;
import com.reality.neoforge.network.eventrules.ClientboundEventRuleSetVersionPayload;
import com.reality.neoforge.network.eventrules.ClientboundSyncDraftEventRulesPayload;
import com.reality.neoforge.network.eventrules.ServerboundDeleteDraftEventRulePayload;
import com.reality.neoforge.network.eventrules.ServerboundPublishEventRulesPayload;
import com.reality.neoforge.network.eventrules.ServerboundRequestDraftEventRulesPayload;
import com.reality.neoforge.network.eventrules.ServerboundRevertDraftEventRulesPayload;
import com.reality.neoforge.network.eventrules.ServerboundRollbackEventRulesPayload;
import com.reality.neoforge.network.eventrules.ServerboundSaveDraftEventRulePayload;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("Event Rule Network Payload Codec Tests")
class EventRuleNetworkPayloadTest {

    private EventActionRule createSampleRule() {
        return new EventActionRule(
                "rule_sanity_low",
                "interval_10s",
                EventType.INTERVAL,
                new ComparisonCondition(
                        VariableReference.player("reality:sanity"),
                        ComparisonOperator.LESS_THAN,
                        30.0
                ),
                TargetSelectorDefinition.currentPlayer(),
                List.of(new ActionDefinition(ActionType.ADD_VARIABLE, "reality:sanity", -1.0, null)),
                "if (executor.sanity < 30) { executor.sanity -= 1; }",
                true,
                100,
                TimeSource.ACTIVE_PLAY_TIME,
                200L
        );
    }

    @Test
    @DisplayName("ClientboundEventRuleSetVersionPayload serialization roundtrip")
    void testVersionPayloadRoundtrip() {
        ClientboundEventRuleSetVersionPayload original = new ClientboundEventRuleSetVersionPayload(5L, 123456789L, "v5 published");
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());

        ClientboundEventRuleSetVersionPayload.STREAM_CODEC.encode(buf, original);
        ClientboundEventRuleSetVersionPayload decoded = ClientboundEventRuleSetVersionPayload.STREAM_CODEC.decode(buf);

        assertEquals(5L, decoded.version());
        assertEquals(123456789L, decoded.publishedTimestamp());
        assertEquals("v5 published", decoded.description());
    }

    @Test
    @DisplayName("ClientboundSyncDraftEventRulesPayload roundtrip")
    void testSyncDraftPayloadRoundtrip() {
        EventActionRule rule = createSampleRule();
        ClientboundSyncDraftEventRulesPayload original = new ClientboundSyncDraftEventRulesPayload(
                3L,
                987654321L,
                "Draft snapshot",
                List.of(rule)
        );

        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        ClientboundSyncDraftEventRulesPayload.STREAM_CODEC.encode(buf, original);
        ClientboundSyncDraftEventRulesPayload decoded = ClientboundSyncDraftEventRulesPayload.STREAM_CODEC.decode(buf);

        assertEquals(3L, decoded.baseVersion());
        assertEquals(987654321L, decoded.modifiedTimestamp());
        assertEquals("Draft snapshot", decoded.description());
        assertEquals(1, decoded.rules().size());

        EventActionRule decodedRule = decoded.rules().get(0);
        assertEquals("rule_sanity_low", decodedRule.ruleId());
        assertEquals("interval_10s", decodedRule.eventId());
        assertEquals(EventType.INTERVAL, decodedRule.eventType());
        assertEquals(TimeSource.ACTIVE_PLAY_TIME, decodedRule.timeSource());
        assertEquals(200L, decodedRule.intervalTicks());
        assertNotNull(decodedRule.condition());
        assertTrue(decodedRule.hasScript());
        assertEquals("if (executor.sanity < 30) { executor.sanity -= 1; }", decodedRule.scriptSource());
    }

    @Test
    @DisplayName("ServerboundRequestDraftEventRulesPayload roundtrip")
    void testRequestDraftPayloadRoundtrip() {
        ServerboundRequestDraftEventRulesPayload original = new ServerboundRequestDraftEventRulesPayload();
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());

        ServerboundRequestDraftEventRulesPayload.STREAM_CODEC.encode(buf, original);
        ServerboundRequestDraftEventRulesPayload decoded = ServerboundRequestDraftEventRulesPayload.STREAM_CODEC.decode(buf);

        assertNotNull(decoded);
    }

    @Test
    @DisplayName("ServerboundSaveDraftEventRulePayload roundtrip")
    void testSaveDraftPayloadRoundtrip() {
        EventActionRule rule = createSampleRule();
        ServerboundSaveDraftEventRulePayload original = new ServerboundSaveDraftEventRulePayload(rule);

        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        ServerboundSaveDraftEventRulePayload.STREAM_CODEC.encode(buf, original);
        ServerboundSaveDraftEventRulePayload decoded = ServerboundSaveDraftEventRulePayload.STREAM_CODEC.decode(buf);

        assertEquals("rule_sanity_low", decoded.rule().ruleId());
        assertEquals("if (executor.sanity < 30) { executor.sanity -= 1; }", decoded.rule().scriptSource());
    }

    @Test
    @DisplayName("ServerboundDeleteDraftEventRulePayload roundtrip")
    void testDeleteDraftPayloadRoundtrip() {
        ServerboundDeleteDraftEventRulePayload original = new ServerboundDeleteDraftEventRulePayload("del_123");
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());

        ServerboundDeleteDraftEventRulePayload.STREAM_CODEC.encode(buf, original);
        ServerboundDeleteDraftEventRulePayload decoded = ServerboundDeleteDraftEventRulePayload.STREAM_CODEC.decode(buf);

        assertEquals("del_123", decoded.ruleId());
    }

    @Test
    @DisplayName("ServerboundPublishEventRulesPayload roundtrip")
    void testPublishPayloadRoundtrip() {
        ServerboundPublishEventRulesPayload original = new ServerboundPublishEventRulesPayload("Release 1.0");
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());

        ServerboundPublishEventRulesPayload.STREAM_CODEC.encode(buf, original);
        ServerboundPublishEventRulesPayload decoded = ServerboundPublishEventRulesPayload.STREAM_CODEC.decode(buf);

        assertEquals("Release 1.0", decoded.comment());
    }

    @Test
    @DisplayName("ServerboundRevertDraftEventRulesPayload roundtrip")
    void testRevertDraftPayloadRoundtrip() {
        ServerboundRevertDraftEventRulesPayload original = new ServerboundRevertDraftEventRulesPayload();
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());

        ServerboundRevertDraftEventRulesPayload.STREAM_CODEC.encode(buf, original);
        ServerboundRevertDraftEventRulesPayload decoded = ServerboundRevertDraftEventRulesPayload.STREAM_CODEC.decode(buf);

        assertNotNull(decoded);
    }

    @Test
    @DisplayName("ServerboundRollbackEventRulesPayload roundtrip")
    void testRollbackPayloadRoundtrip() {
        ServerboundRollbackEventRulesPayload original = new ServerboundRollbackEventRulesPayload(2L);
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());

        ServerboundRollbackEventRulesPayload.STREAM_CODEC.encode(buf, original);
        ServerboundRollbackEventRulesPayload decoded = ServerboundRollbackEventRulesPayload.STREAM_CODEC.decode(buf);

        assertEquals(2L, decoded.targetVersion());
    }
}
