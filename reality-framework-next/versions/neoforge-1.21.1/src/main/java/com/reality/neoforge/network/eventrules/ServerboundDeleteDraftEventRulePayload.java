package com.reality.neoforge.network.eventrules;

import com.reality.neoforge.RealityMod;
import com.reality.neoforge.server.editor.eventrule.ServerEventRuleEditorHandler;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.Objects;

public record ServerboundDeleteDraftEventRulePayload(String ruleId) implements CustomPacketPayload {

    public static final Type<ServerboundDeleteDraftEventRulePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "delete_draft_event_rule"));

    public static final StreamCodec<FriendlyByteBuf, ServerboundDeleteDraftEventRulePayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, payload) -> buf.writeUtf(payload.ruleId(), 128),
                    buf -> new ServerboundDeleteDraftEventRulePayload(buf.readUtf(128))
            );

    public ServerboundDeleteDraftEventRulePayload {
        Objects.requireNonNull(ruleId, "ruleId must not be null");
    }

    public static void handle(ServerboundDeleteDraftEventRulePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer serverPlayer) {
                ServerEventRuleEditorHandler.handleDeleteDraftRule(serverPlayer, payload.ruleId());
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
