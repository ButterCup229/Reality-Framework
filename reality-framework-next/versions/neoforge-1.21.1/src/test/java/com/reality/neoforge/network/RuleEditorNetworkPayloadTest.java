package com.reality.neoforge.network;

import com.reality.core.rule.condition.ComparisonCondition;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.rule.id.RuleId;
import com.reality.core.rule.model.RuleDefinition;
import com.reality.core.rule.model.RulePropertyValue;
import com.reality.core.rule.model.TargetKey;
import com.reality.core.rule.model.TargetScope;
import com.reality.core.rule.model.TargetSelector;
import com.reality.core.rule.model.VariableReference;
import com.reality.neoforge.network.rules.ClientboundSyncDraftRulesPayload;
import com.reality.neoforge.network.rules.ServerboundCopyDraftRulePayload;
import com.reality.neoforge.network.rules.ServerboundDeleteDraftRulePayload;
import com.reality.neoforge.network.rules.ServerboundPublishRulesPayload;
import com.reality.neoforge.network.rules.ServerboundRequestDraftRulesPayload;
import com.reality.neoforge.network.rules.ServerboundRevertDraftPayload;
import com.reality.neoforge.network.rules.ServerboundRollbackRulesPayload;
import com.reality.neoforge.network.rules.ServerboundSaveDraftRulePayload;
import com.reality.neoforge.network.rules.ServerboundSetRuleEnabledPayload;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("Rule Studio Network Payload Codec Tests")
class RuleEditorNetworkPayloadTest {

    private RuleDefinition createSampleRule(String idStr, String name, int priority) {
        return new RuleDefinition(
                RuleId.parse(idStr),
                name,
                "Test description",
                TargetSelector.type(TargetKey.parse("minecraft:grass_block")),
                priority,
                0,
                1,
                0,
                true,
                new ComparisonCondition(
                        VariableReference.player("reality:sanity"),
                        ComparisonOperator.LESS_THAN_OR_EQUAL,
                        50.0
                ),
                Map.of(
                        "visual_block", RulePropertyValue.text("minecraft:dirt"),
                        "light_level", RulePropertyValue.number(12.0),
                        "hallucination", RulePropertyValue.flag(true)
                ),
                List.of()
        );
    }

    @Test
    @DisplayName("RequestDraftRulesPayload codec roundtrip")
    void testRequestDraftRulesCodec() {
        ServerboundRequestDraftRulesPayload original = new ServerboundRequestDraftRulesPayload();
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());

        ServerboundRequestDraftRulesPayload.STREAM_CODEC.encode(buffer, original);
        ServerboundRequestDraftRulesPayload decoded = ServerboundRequestDraftRulesPayload.STREAM_CODEC.decode(buffer);

        assertNotNull(decoded);
    }

    @Test
    @DisplayName("SyncDraftRulesPayload codec roundtrip with multiple rules and properties")
    void testSyncDraftRulesCodec() {
        RuleDefinition r1 = createSampleRule("reality:r1", "Rule 1", 10);
        RuleDefinition r2 = createSampleRule("reality:r2", "Rule 2", 20);

        ClientboundSyncDraftRulesPayload original = new ClientboundSyncDraftRulesPayload(
                3L,
                123456789L,
                "Draft test desc",
                List.of(r1, r2)
        );

        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        ClientboundSyncDraftRulesPayload.STREAM_CODEC.encode(buffer, original);
        ClientboundSyncDraftRulesPayload decoded = ClientboundSyncDraftRulesPayload.STREAM_CODEC.decode(buffer);

        assertEquals(3L, decoded.baseVersion());
        assertEquals(123456789L, decoded.modifiedTimestamp());
        assertEquals("Draft test desc", decoded.description());
        assertEquals(2, decoded.rules().size());

        RuleDefinition decR1 = decoded.rules().stream()
                .filter(r -> r.id().equals(RuleId.parse("reality:r1")))
                .findFirst().orElseThrow();
        assertEquals("Rule 1", decR1.displayName());
        assertEquals(TargetScope.TYPE, decR1.target().scope());
        assertEquals(RulePropertyValue.text("minecraft:dirt"), decR1.propertyOverrides().get("visual_block"));
        assertEquals(RulePropertyValue.number(12.0), decR1.propertyOverrides().get("light_level"));
        assertEquals(RulePropertyValue.flag(true), decR1.propertyOverrides().get("hallucination"));
    }

    @Test
    @DisplayName("SaveDraftRulePayload codec roundtrip")
    void testSaveDraftRuleCodec() {
        RuleDefinition rule = createSampleRule("reality:saved_rule", "Saved Rule", 15);
        ServerboundSaveDraftRulePayload original = new ServerboundSaveDraftRulePayload(rule);

        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        ServerboundSaveDraftRulePayload.STREAM_CODEC.encode(buffer, original);
        ServerboundSaveDraftRulePayload decoded = ServerboundSaveDraftRulePayload.STREAM_CODEC.decode(buffer);

        assertEquals(rule.id(), decoded.rule().id());
        assertEquals(rule.displayName(), decoded.rule().displayName());
        assertEquals(rule.priority(), decoded.rule().priority());
        assertEquals(rule.propertyOverrides(), decoded.rule().propertyOverrides());
    }

    @Test
    @DisplayName("DeleteDraftRulePayload codec roundtrip")
    void testDeleteDraftRuleCodec() {
        ServerboundDeleteDraftRulePayload original = new ServerboundDeleteDraftRulePayload(RuleId.parse("reality:to_delete"));
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());

        ServerboundDeleteDraftRulePayload.STREAM_CODEC.encode(buffer, original);
        ServerboundDeleteDraftRulePayload decoded = ServerboundDeleteDraftRulePayload.STREAM_CODEC.decode(buffer);

        assertEquals(RuleId.parse("reality:to_delete"), decoded.ruleId());
    }

    @Test
    @DisplayName("SetRuleEnabledPayload codec roundtrip")
    void testSetRuleEnabledCodec() {
        ServerboundSetRuleEnabledPayload original = new ServerboundSetRuleEnabledPayload(RuleId.parse("reality:toggle_me"), false);
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());

        ServerboundSetRuleEnabledPayload.STREAM_CODEC.encode(buffer, original);
        ServerboundSetRuleEnabledPayload decoded = ServerboundSetRuleEnabledPayload.STREAM_CODEC.decode(buffer);

        assertEquals(RuleId.parse("reality:toggle_me"), decoded.ruleId());
        assertEquals(false, decoded.enabled());
    }

    @Test
    @DisplayName("CopyDraftRulePayload codec roundtrip")
    void testCopyDraftRuleCodec() {
        ServerboundCopyDraftRulePayload original = new ServerboundCopyDraftRulePayload(
                RuleId.parse("reality:source"),
                RuleId.parse("reality:target_copy"),
                "Copied Rule"
        );
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());

        ServerboundCopyDraftRulePayload.STREAM_CODEC.encode(buffer, original);
        ServerboundCopyDraftRulePayload decoded = ServerboundCopyDraftRulePayload.STREAM_CODEC.decode(buffer);

        assertEquals(RuleId.parse("reality:source"), decoded.sourceId());
        assertEquals(RuleId.parse("reality:target_copy"), decoded.targetId());
        assertEquals("Copied Rule", decoded.newDisplayName());
    }

    @Test
    @DisplayName("PublishRulesPayload codec roundtrip")
    void testPublishRulesCodec() {
        ServerboundPublishRulesPayload original = new ServerboundPublishRulesPayload("Release 1.0 notes");
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());

        ServerboundPublishRulesPayload.STREAM_CODEC.encode(buffer, original);
        ServerboundPublishRulesPayload decoded = ServerboundPublishRulesPayload.STREAM_CODEC.decode(buffer);

        assertEquals("Release 1.0 notes", decoded.comment());
    }

    @Test
    @DisplayName("RollbackRulesPayload codec roundtrip")
    void testRollbackRulesCodec() {
        ServerboundRollbackRulesPayload original = new ServerboundRollbackRulesPayload(5L);
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());

        ServerboundRollbackRulesPayload.STREAM_CODEC.encode(buffer, original);
        ServerboundRollbackRulesPayload decoded = ServerboundRollbackRulesPayload.STREAM_CODEC.decode(buffer);

        assertEquals(5L, decoded.targetVersion());
    }

    @Test
    @DisplayName("RollbackRulesPayload rejects a negative history version before it reaches server storage")
    void rollbackRulesRejectsNegativeVersion() {
        assertThrows(IllegalArgumentException.class, () -> new ServerboundRollbackRulesPayload(-1L));
    }

    @Test
    @DisplayName("RevertDraftPayload codec roundtrip")
    void testRevertDraftCodec() {
        ServerboundRevertDraftPayload original = new ServerboundRevertDraftPayload();
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());

        ServerboundRevertDraftPayload.STREAM_CODEC.encode(buffer, original);
        ServerboundRevertDraftPayload decoded = ServerboundRevertDraftPayload.STREAM_CODEC.decode(buffer);

        assertNotNull(decoded);
    }
}
