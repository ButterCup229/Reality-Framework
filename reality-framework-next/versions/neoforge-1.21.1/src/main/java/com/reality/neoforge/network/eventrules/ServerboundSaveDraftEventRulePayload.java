package com.reality.neoforge.network.eventrules;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import com.reality.common.event.store.EventRuleStore;
import com.reality.core.event.EventActionRule;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.server.editor.eventrule.ServerEventRuleEditorHandler;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.List;
import java.util.Objects;

public record ServerboundSaveDraftEventRulePayload(EventActionRule rule) implements CustomPacketPayload {

    public static final int MAX_PAYLOAD_BYTES = 524288; // 512KB

    public static final Type<ServerboundSaveDraftEventRulePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "save_draft_event_rule"));

    public static final StreamCodec<FriendlyByteBuf, ServerboundSaveDraftEventRulePayload> STREAM_CODEC =
            StreamCodec.of(
                    ServerboundSaveDraftEventRulePayload::write,
                    ServerboundSaveDraftEventRulePayload::read
            );

    public ServerboundSaveDraftEventRulePayload {
        Objects.requireNonNull(rule, "rule must not be null");
    }

    public static void write(FriendlyByteBuf buf, ServerboundSaveDraftEventRulePayload payload) {
        JsonArray arr = EventRuleStore.serializeRulesArray(List.of(payload.rule()));
        buf.writeUtf(arr.toString(), MAX_PAYLOAD_BYTES);
    }

    public static ServerboundSaveDraftEventRulePayload read(FriendlyByteBuf buf) {
        String json = buf.readUtf(MAX_PAYLOAD_BYTES);
        JsonArray arr = JsonParser.parseString(json).getAsJsonArray();
        List<EventActionRule> rules = EventRuleStore.deserializeRulesArray(arr);
        if (rules.isEmpty()) {
            throw new IllegalArgumentException("No EventActionRule deserialized from payload");
        }
        return new ServerboundSaveDraftEventRulePayload(rules.get(0));
    }

    public static void handle(ServerboundSaveDraftEventRulePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer serverPlayer) {
                ServerEventRuleEditorHandler.handleSaveDraftRule(serverPlayer, payload.rule());
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
