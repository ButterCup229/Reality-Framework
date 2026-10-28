package com.reality.neoforge.network.item;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.reality.common.editor.variable.VariableEditorService;
import com.reality.common.realityitem.JsonRealityItemStore;
import com.reality.core.realityitem.RealityItemDefinition;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.reality.NeoForgeRealityItemService;
import com.reality.neoforge.item.reality.RealityItemData;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.io.IOException;
import java.util.Objects;

/**
 * Serverbound payload to create/update and optionally receive a Reality Item definition in-game.
 */
public record ServerboundSaveRealityItemPayload(
        java.util.UUID requestId,
        RealityItemDefinition definition,
        boolean giveToPlayer
) implements CustomPacketPayload {

    public static final int MAX_PAYLOAD_BYTES = 30000; // Below the serverbound custom payload wire limit.

    public static final Type<ServerboundSaveRealityItemPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "save_reality_item"));

    public static final StreamCodec<FriendlyByteBuf, ServerboundSaveRealityItemPayload> STREAM_CODEC =
            StreamCodec.of(
                    ServerboundSaveRealityItemPayload::write,
                    ServerboundSaveRealityItemPayload::read
            );

    public ServerboundSaveRealityItemPayload {
        Objects.requireNonNull(definition, "definition must not be null");
        Objects.requireNonNull(requestId);
        if (JsonRealityItemStore.serialize(definition).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length > MAX_PAYLOAD_BYTES)
            throw new IllegalArgumentException("物品定义超过 30 KB，请减少阶段或说明文本");
    }
    public ServerboundSaveRealityItemPayload(RealityItemDefinition definition, boolean give) { this(java.util.UUID.randomUUID(),definition,give); }

    public static void write(FriendlyByteBuf buf, ServerboundSaveRealityItemPayload payload) {
        JsonObject obj = JsonRealityItemStore.serialize(payload.definition());
        buf.writeUUID(payload.requestId);
        buf.writeUtf(obj.toString(), MAX_PAYLOAD_BYTES);
        buf.writeBoolean(payload.giveToPlayer());
    }

    public static ServerboundSaveRealityItemPayload read(FriendlyByteBuf buf) {
        var request = buf.readUUID();
        String json = buf.readUtf(MAX_PAYLOAD_BYTES);
        JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
        RealityItemDefinition def = JsonRealityItemStore.deserialize(obj);
        boolean give = buf.readBoolean();
        return new ServerboundSaveRealityItemPayload(request, def, give);
    }

    public static void handle(ServerboundSaveRealityItemPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }

            if (!player.hasPermissions(VariableEditorService.CREATOR_PERMISSION_LEVEL)) {
                reply(player,payload.requestId,false,"权限不足，未保存");
                player.sendSystemMessage(Component.literal("§c[Reality] 权限不足: 仅限管理员/创作者制作并保存自定义物品"));
                return;
            }

            RealityItemDefinition def = payload.definition();
            var service = NeoForgeRealityItemService.getInstance();
            var store = service.getItemStore();
            if (store == null) { reply(player,payload.requestId,false,"物品存储未就绪，未保存"); return; }
            try {
                com.reality.neoforge.item.reality.RealityItemSaveValidation.validate(def);
                var next = new java.util.ArrayList<>(service.getRegistry().all());
                next.removeIf(d -> d.id().equals(def.id())); next.add(def);
                if (JsonRealityItemStore.serializeAll(next).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 900000)
                    throw new IllegalArgumentException("物品库超过当前同步容量，未保存");
            } catch (RuntimeException error) { reply(player,payload.requestId,false,error.getMessage()); return; }
            if (store != null) {
                try {
                    store.save(def);
                } catch (IOException | RuntimeException e) {
                    reply(player,payload.requestId,false,"保存文件失败，未发布: " + e.getMessage());
                    player.sendSystemMessage(Component.literal("§c[Reality] 保存物品文件失败: " + e.getMessage()));
                    return;
                }
            }

            // Register and sync to all players
            service.getRegistry().register(def);
            com.reality.neoforge.network.NeoForgeNetworkHandler.broadcastSyncRealityItems(service.getRegistry().all());
            reply(player,payload.requestId,true,"已保存并发布物品: " + def.id());

            player.sendSystemMessage(Component.literal("§a[Reality] 成功保存并发布自定义物品: §e" + def.id() + " §7(" + def.defaultVisual().displayName() + "§7)"));

            if (payload.giveToPlayer()) {
                var carrierLoc = ResourceLocation.fromNamespaceAndPath(def.defaultCarrier().namespace(), def.defaultCarrier().path());
                var item = BuiltInRegistries.ITEM.get(carrierLoc);
                if (item != null && item != net.minecraft.world.item.Items.AIR) {
                    ItemStack stack = new ItemStack(item, 1);
                    RealityItemData.setRealityItemId(stack, def.id());
                    if (!player.getInventory().add(stack)) {
                        player.drop(stack, false);
                    }
                    player.sendSystemMessage(Component.literal("§e✓ 已将制作好的自定义物品放入你的物品栏！"));
                }
            }
        });
    }

    private static void reply(ServerPlayer player, java.util.UUID request, boolean success, String message) {
        if (message == null) message = "物品保存失败";
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                new com.reality.neoforge.network.editor.ClientboundEntityEditorResultPayload(request,success,0,message.substring(0,Math.min(1000,message.length()))));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
