package com.reality.neoforge.network;

import com.reality.core.id.VariableId;
import com.reality.core.metadata.RealityVersions;
import com.reality.core.validation.ValidationResult;
import com.reality.core.variable.VariableDefinition;
import com.reality.core.variable.VariableType;
import com.reality.neoforge.RealityMod;
import com.reality.common.editor.variable.VariableEditorService;
import com.reality.common.editor.variable.VariableDefinitionStorageException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.Objects;

/**
 * Serverbound packet requesting to save or update a variable definition.
 * Requires permission level 2 (OP / LAN Host).
 */
public record ServerboundSaveVariableDefinitionPayload(
        int protocolVersion,
        VariableDefinition definition
) implements CustomPacketPayload {

    public static final Type<ServerboundSaveVariableDefinitionPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "save_variable_definition"));

    public static final StreamCodec<FriendlyByteBuf, ServerboundSaveVariableDefinitionPayload> STREAM_CODEC =
            StreamCodec.of(
                    ServerboundSaveVariableDefinitionPayload::write,
                    ServerboundSaveVariableDefinitionPayload::read
            );

    public ServerboundSaveVariableDefinitionPayload {
        Objects.requireNonNull(definition, "definition must not be null");
    }

    public static ServerboundSaveVariableDefinitionPayload of(VariableDefinition definition) {
        return new ServerboundSaveVariableDefinitionPayload(RealityVersions.PROTOCOL_VERSION, definition);
    }

    public static void write(FriendlyByteBuf buf, ServerboundSaveVariableDefinitionPayload payload) {
        buf.writeVarInt(payload.protocolVersion());
        VariableDefinition def = payload.definition();
        buf.writeUtf(def.id().toString(), 128);
        buf.writeUtf(def.displayName(), 128);
        buf.writeEnum(def.type());
        buf.writeDouble(def.min());
        buf.writeDouble(def.max());
        buf.writeDouble(def.defaultValue());
        buf.writeUtf(def.description(), 512);
            buf.writeEnum(def.domain());
            buf.writeBoolean(def.minimumEnabled());
            buf.writeBoolean(def.maximumEnabled());
            buf.writeBoolean(def.playerVisible());
    }

    public static ServerboundSaveVariableDefinitionPayload read(FriendlyByteBuf buf) {
        int protocolVersion = buf.readVarInt();
        if (protocolVersion != RealityVersions.PROTOCOL_VERSION) {
            throw new IllegalArgumentException("Unsupported protocol version: " + protocolVersion);
        }
        String rawId = buf.readUtf(128);
        String displayName = buf.readUtf(128);
        VariableType type = buf.readEnum(VariableType.class);
        double min = buf.readDouble();
        double max = buf.readDouble();
        double defaultValue = buf.readDouble();
        String description = buf.readUtf(512);
            var domain = buf.readEnum(com.reality.core.variable.VariableDomain.class);
            boolean minimumEnabled = buf.readBoolean();
            boolean maximumEnabled = buf.readBoolean();
            boolean playerVisible = buf.readBoolean();

        VariableDefinition def = new VariableDefinition(
                VariableId.parse(rawId),
                displayName,
                type,
                min,
                max,
                defaultValue,
                description, domain, minimumEnabled, maximumEnabled, playerVisible
        );
        return new ServerboundSaveVariableDefinitionPayload(protocolVersion, def);
    }

    public static void handle(ServerboundSaveVariableDefinitionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }

            // Strict server-side permission check: requires permission level >= 2
            if (!player.hasPermissions(VariableEditorService.CREATOR_PERMISSION_LEVEL)) {
                RealityMod.LOGGER.warn("[RealityFramework] Player {} attempted to save variable definition without permission", player.getScoreboardName());
                player.sendSystemMessage(Component.literal("§c[Reality] 权限不足：需要管理员 (OP 等级 2) 权限。"));
                return;
            }

            VariableDefinition def = payload.definition();
            ValidationResult validation = new VariableEditorService().validateDefinition(def);

            if (!validation.isValid()) {
                RealityMod.LOGGER.warn("[RealityFramework] Rejected invalid variable definition from {}: {}",
                        player.getScoreboardName(), validation.errors());
                player.sendSystemMessage(Component.literal("§c[Reality] 变量定义校验失败: " + validation.errors().get(0)));
                return;
            }

            // Persist first, then expose and synchronize the definition. A UI success must
            // survive a server restart; an I/O failure leaves the live registry unchanged.
            var manager = RealityMod.getInstance().getPlayerStateManager();
            if (manager != null) {
                try {
                    manager.saveDefinition(def);
                    RealityMod.LOGGER.info("[RealityFramework] Saved variable definition '{}' by {}",
                            def.id(), player.getScoreboardName());
                    NeoForgeNetworkHandler.broadcastDefinitions(manager.getVariableRegistry().all());
                    player.sendSystemMessage(Component.literal("§a[Reality] 已成功保存变量定义: " + def.id()));
                } catch (VariableDefinitionStorageException | IllegalStateException exception) {
                    RealityMod.LOGGER.error("[RealityFramework] Failed to persist variable definition " + def.id(), exception);
                    player.sendSystemMessage(Component.literal("§c[Reality] 无法保存变量定义: " + exception.getMessage()));
                }
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
