package com.reality.neoforge.network;

import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.common.editor.variable.VariableEditorService;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.Objects;
import java.util.UUID;

/** Creator-only request to view one online player's authoritative current value. */
public record ServerboundRequestPlayerVariableValuePayload(UUID targetPlayerId, VariableId variableId)
        implements CustomPacketPayload {

    public static final Type<ServerboundRequestPlayerVariableValuePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "request_player_variable_value"));

    public static final StreamCodec<FriendlyByteBuf, ServerboundRequestPlayerVariableValuePayload> STREAM_CODEC =
            StreamCodec.of(
                    (buffer, payload) -> {
                        buffer.writeUUID(payload.targetPlayerId());
                        buffer.writeUtf(payload.variableId().toString(), 128);
                    },
                    buffer -> new ServerboundRequestPlayerVariableValuePayload(
                            buffer.readUUID(), VariableId.parse(buffer.readUtf(128)))
            );

    public ServerboundRequestPlayerVariableValuePayload {
        Objects.requireNonNull(targetPlayerId, "targetPlayerId must not be null");
        Objects.requireNonNull(variableId, "variableId must not be null");
    }

    public static void handle(ServerboundRequestPlayerVariableValuePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer creator)) {
                return;
            }
            if (!creator.hasPermissions(VariableEditorService.CREATOR_PERMISSION_LEVEL)) {
                RealityMod.LOGGER.warn("[RealityFramework] Player {} attempted to inspect a variable without permission",
                        creator.getScoreboardName());
                creator.sendSystemMessage(Component.literal("§c[Reality] Permission denied: Creator (OP) privileges required."));
                return;
            }

            var manager = RealityMod.getInstance().getPlayerStateManager();
            ServerPlayer target = creator.server.getPlayerList().getPlayer(payload.targetPlayerId());
            var definition = manager.getVariableRegistry().find(payload.variableId());
            if (target == null || definition.isEmpty()) {
                creator.sendSystemMessage(Component.literal("§c[Reality] Target player or variable definition was not found."));
                return;
            }
            if (!manager.hasVariableValue(target, definition.get())) {
                creator.sendSystemMessage(Component.literal("§c[Reality] 此数值不属于玩家，或所选玩家尚未被给予此数值。"));
                return;
            }
            double value = manager.getVariableValue(target, definition.get());
            NeoForgeNetworkHandler.sendEditorValue(creator, target.getUUID(), definition.get().id(), value);
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
