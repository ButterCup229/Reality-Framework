package com.reality.neoforge.network.eventrules;

import com.reality.neoforge.RealityMod;
import com.reality.neoforge.server.editor.eventrule.ServerEventRuleEditorHandler;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record ServerboundRollbackEventRulesPayload(long targetVersion) implements CustomPacketPayload {

    public static final Type<ServerboundRollbackEventRulesPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "rollback_event_rules"));

    public static final StreamCodec<FriendlyByteBuf, ServerboundRollbackEventRulesPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, payload) -> buf.writeVarLong(payload.targetVersion()),
                    buf -> new ServerboundRollbackEventRulesPayload(buf.readVarLong())
            );

    public static void handle(ServerboundRollbackEventRulesPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer serverPlayer) {
                ServerEventRuleEditorHandler.handleRollback(serverPlayer, payload.targetVersion());
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
