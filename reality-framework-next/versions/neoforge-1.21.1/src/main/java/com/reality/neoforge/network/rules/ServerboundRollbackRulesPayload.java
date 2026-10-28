package com.reality.neoforge.network.rules;

import com.reality.neoforge.RealityMod;
import com.reality.neoforge.server.editor.rule.ServerRuleEditorHandler;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record ServerboundRollbackRulesPayload(long targetVersion) implements CustomPacketPayload {

    public ServerboundRollbackRulesPayload {
        if (targetVersion < 0) {
            throw new IllegalArgumentException("targetVersion must not be negative");
        }
    }

    public static final Type<ServerboundRollbackRulesPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "rollback_rules"));

    public static final StreamCodec<FriendlyByteBuf, ServerboundRollbackRulesPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, payload) -> buf.writeVarLong(payload.targetVersion()),
                    buf -> new ServerboundRollbackRulesPayload(buf.readVarLong())
            );

    public static void handle(ServerboundRollbackRulesPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer serverPlayer) {
                ServerRuleEditorHandler.handleRollback(serverPlayer, payload.targetVersion());
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
