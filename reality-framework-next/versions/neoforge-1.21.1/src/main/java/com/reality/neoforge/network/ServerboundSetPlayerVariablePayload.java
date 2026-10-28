package com.reality.neoforge.network;

import com.reality.common.editor.variable.VariableEditorService;
import com.reality.core.id.VariableId;
import com.reality.core.metadata.RealityVersions;
import com.reality.core.variable.VariableDefinition;
import com.reality.neoforge.RealityMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Serverbound packet requesting to set a variable value on a target player.
 * Requires permission level 2 (OP / LAN Host).
 */
public record ServerboundSetPlayerVariablePayload(
        int protocolVersion,
        UUID targetPlayerId,
        VariableId variableId,
        double value
) implements CustomPacketPayload {

    public static final Type<ServerboundSetPlayerVariablePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "set_player_variable"));

    public static final StreamCodec<FriendlyByteBuf, ServerboundSetPlayerVariablePayload> STREAM_CODEC =
            StreamCodec.of(
                    ServerboundSetPlayerVariablePayload::write,
                    ServerboundSetPlayerVariablePayload::read
            );

    public ServerboundSetPlayerVariablePayload {
        Objects.requireNonNull(targetPlayerId, "targetPlayerId must not be null");
        Objects.requireNonNull(variableId, "variableId must not be null");
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("Variable value must be finite: " + value);
        }
    }

    public static ServerboundSetPlayerVariablePayload of(UUID targetPlayerId, VariableId variableId, double value) {
        return new ServerboundSetPlayerVariablePayload(RealityVersions.PROTOCOL_VERSION, targetPlayerId, variableId, value);
    }

    public static void write(FriendlyByteBuf buf, ServerboundSetPlayerVariablePayload payload) {
        buf.writeVarInt(payload.protocolVersion());
        buf.writeUUID(payload.targetPlayerId());
        buf.writeUtf(payload.variableId().toString(), 128);
        buf.writeDouble(payload.value());
    }

    public static ServerboundSetPlayerVariablePayload read(FriendlyByteBuf buf) {
        int protocolVersion = buf.readVarInt();
        if (protocolVersion != RealityVersions.PROTOCOL_VERSION) {
            throw new IllegalArgumentException("Unsupported protocol version: " + protocolVersion);
        }

        UUID targetPlayerId = buf.readUUID();
        String rawId = buf.readUtf(128);
        VariableId variableId = VariableId.parse(rawId);
        double value = buf.readDouble();

        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("Non-finite variable value in set packet: " + value);
        }

        return new ServerboundSetPlayerVariablePayload(protocolVersion, targetPlayerId, variableId, value);
    }

    public static void handle(ServerboundSetPlayerVariablePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }

            // Strict server-side permission check: requires permission level >= 2
            if (!player.hasPermissions(VariableEditorService.CREATOR_PERMISSION_LEVEL)) {
                RealityMod.LOGGER.warn("[RealityFramework] Player {} attempted to set variable without permission", player.getScoreboardName());
                player.sendSystemMessage(Component.literal("§c[Reality] 权限不足：需要管理员 (OP 等级 2) 权限。"));
                return;
            }

            var mod = RealityMod.getInstance();
            if (mod == null || mod.getPlayerStateManager() == null) {
                RealityMod.LOGGER.error("[RealityFramework] PlayerStateManager is not initialized");
                return;
            }

            var manager = mod.getPlayerStateManager();
            ServerPlayer targetPlayer = player.server.getPlayerList().getPlayer(payload.targetPlayerId());
            if (targetPlayer == null) {
                player.sendSystemMessage(Component.literal("§c[Reality] 目标玩家不在线或未找到。"));
                return;
            }

            Optional<VariableDefinition> defOpt = manager.getVariableRegistry().find(payload.variableId());
            if (defOpt.isEmpty()) {
                player.sendSystemMessage(Component.literal("§c[Reality] 未找到变量定义: " + payload.variableId()));
                return;
            }

            VariableDefinition def = defOpt.get();
            try {
                double clamped = manager.setAndSyncVariable(targetPlayer, def, payload.value());
                player.sendSystemMessage(Component.literal("§a[Reality] 已将玩家 " + targetPlayer.getScoreboardName() + " 的变量 " + def.id() + " 设为 " + clamped));
                RealityMod.LOGGER.info("[RealityFramework] Creator {} set variable '{}' for player {} to {}",
                        player.getScoreboardName(), def.id(), targetPlayer.getScoreboardName(), clamped);
            } catch (Exception e) {
                RealityMod.LOGGER.error("[RealityFramework] Failed to set variable for player " + targetPlayer.getScoreboardName(), e);
                player.sendSystemMessage(Component.literal("§c[Reality] 更新玩家变量失败: " + e.getMessage()));
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
