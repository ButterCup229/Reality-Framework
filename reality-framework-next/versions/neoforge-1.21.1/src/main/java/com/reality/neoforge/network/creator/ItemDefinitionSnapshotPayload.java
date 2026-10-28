package com.reality.neoforge.network.creator;

import com.reality.common.creator.content.ItemDefinitionSnapshotStore;
import com.reality.common.creator.content.ItemDefinitionProjection;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.neoforge.client.state.ClientItemBlueprintCache;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.nio.charset.StandardCharsets;

/** Same runtime data contract as item templates; excludes private author documents. */
public record ItemDefinitionSnapshotPayload(String reference,ItemBlueprint definition,boolean refresh) implements CustomPacketPayload {
    public static final Type<ItemDefinitionSnapshotPayload> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("reality","item_configuration"));
    public static final StreamCodec<FriendlyByteBuf,ItemDefinitionSnapshotPayload> STREAM_CODEC=StreamCodec.of(
        (buf,p)->{buf.writeUtf(p.reference,64);buf.writeUtf(ItemDefinitionSnapshotStore.fingerprint(p.definition),64);buf.writeBoolean(p.refresh);byte[] data=com.reality.common.creator.schema.CreatorJson.JSON.toJson(p.definition).getBytes(StandardCharsets.UTF_8);if(data.length>ItemDefinitionSnapshotStore.MAX_RECORD_BYTES)throw new IllegalArgumentException("物品配置超出同步容量");buf.writeByteArray(data);},
        buf->{String ref=buf.readUtf(64),publicHash=buf.readUtf(64);boolean refresh=buf.readBoolean();var item=com.reality.common.creator.schema.CreatorJson.JSON.fromJson(new String(buf.readByteArray(ItemDefinitionSnapshotStore.MAX_RECORD_BYTES),StandardCharsets.UTF_8),ItemBlueprint.class);if(!ItemDefinitionProjection.isPublic(item)||!publicHash.equals(ItemDefinitionSnapshotStore.fingerprint(item)))throw new IllegalArgumentException("物品公开投影摘要或字段不符");return new ItemDefinitionSnapshotPayload(ref,item,refresh);});
    public ItemDefinitionSnapshotPayload{if(reference==null||!reference.matches("[0-9a-f]{64}")||definition==null)throw new IllegalArgumentException("无效物品配置快照");definition=ItemDefinitionProjection.create(definition);}
    public static void handle(ItemDefinitionSnapshotPayload payload,IPayloadContext context){context.enqueueWork(()->ClientItemBlueprintCache.acceptSnapshot(payload.reference,payload.definition,payload.refresh));}
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
