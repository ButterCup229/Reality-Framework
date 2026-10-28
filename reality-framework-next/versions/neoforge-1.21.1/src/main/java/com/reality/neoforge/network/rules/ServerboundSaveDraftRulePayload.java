package com.reality.neoforge.network.rules;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.reality.common.rule.store.JsonRuleStore;
import com.reality.core.rule.model.RuleDefinition;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.server.editor.rule.ServerRuleEditorHandler;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.Objects;

public record ServerboundSaveDraftRulePayload(RuleDefinition rule) implements CustomPacketPayload {

    public static final int MAX_PAYLOAD_BYTES = 262144;

    public static final Type<ServerboundSaveDraftRulePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "save_draft_rule"));

    public static final StreamCodec<FriendlyByteBuf, ServerboundSaveDraftRulePayload> STREAM_CODEC =
            StreamCodec.of(
                    ServerboundSaveDraftRulePayload::write,
                    ServerboundSaveDraftRulePayload::read
            );

    public ServerboundSaveDraftRulePayload {
        Objects.requireNonNull(rule, "rule must not be null");
    }

    public static void write(FriendlyByteBuf buf, ServerboundSaveDraftRulePayload payload) {
        JsonObject obj = JsonRuleStore.serializeRule(payload.rule());
        buf.writeUtf(obj.toString(), MAX_PAYLOAD_BYTES);
    }

    public static ServerboundSaveDraftRulePayload read(FriendlyByteBuf buf) {
        String json = buf.readUtf(MAX_PAYLOAD_BYTES);
        JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
        RuleDefinition rule = JsonRuleStore.deserializeRule(obj);
        return new ServerboundSaveDraftRulePayload(rule);
    }

    public static void handle(ServerboundSaveDraftRulePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer serverPlayer) {
                ServerRuleEditorHandler.handleSaveDraftRule(serverPlayer, payload.rule());
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
