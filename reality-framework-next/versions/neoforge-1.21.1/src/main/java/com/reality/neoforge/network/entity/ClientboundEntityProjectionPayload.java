package com.reality.neoforge.network.entity;

import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.state.ClientEntityProjectionCache;
import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.appearance.VisualAssetReference;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.UUID;

/** Resolved per-observer facts only; target/world private variables are not broadcast. */
public record ClientboundEntityProjectionPayload(ResourceLocation dimension, UUID entityId,
        boolean removed, String disguise, String name, boolean hasName, byte glow,
        double health, double maxHealth, boolean showHealth,com.reality.core.creator.content.EntityBlueprint.Visual visual,boolean visible,boolean interactable,EntityBlueprint.SharedBody sharedBody,VisualAssetReference visualAsset,boolean passable) implements CustomPacketPayload {
    // Nine independently animated layers must fit without relying on packet encoder failures.
    static final int MAX_VISUAL_JSON=32768,MAX_ASSET_JSON=4096;
    public ClientboundEntityProjectionPayload(ResourceLocation dimension,UUID entityId,boolean removed,String disguise,String name,boolean hasName,byte glow,double health,double maxHealth,boolean showHealth,EntityBlueprint.Visual visual,boolean visible,boolean interactable,EntityBlueprint.SharedBody sharedBody,VisualAssetReference visualAsset){this(dimension,entityId,removed,disguise,name,hasName,glow,health,maxHealth,showHealth,visual,visible,interactable,sharedBody,visualAsset,false);}
    public ClientboundEntityProjectionPayload(ResourceLocation dimension,UUID entityId,boolean removed,String disguise,String name,boolean hasName,byte glow,double health,double maxHealth,boolean showHealth,EntityBlueprint.Visual visual,boolean visible,boolean interactable,EntityBlueprint.SharedBody sharedBody){this(dimension,entityId,removed,disguise,name,hasName,glow,health,maxHealth,showHealth,visual,visible,interactable,sharedBody,null);}
    public ClientboundEntityProjectionPayload(ResourceLocation dimension,UUID entityId,boolean removed,String disguise,String name,boolean hasName,byte glow,double health,double maxHealth,boolean showHealth,EntityBlueprint.Visual visual,boolean visible,boolean interactable){this(dimension,entityId,removed,disguise,name,hasName,glow,health,maxHealth,showHealth,visual,visible,interactable,EntityBlueprint.SharedBody.inherit());}
    public ClientboundEntityProjectionPayload(ResourceLocation dimension,UUID entityId,boolean removed,String disguise,String name,boolean hasName,byte glow,double health,double maxHealth,boolean showHealth,com.reality.core.creator.content.EntityBlueprint.Visual visual,boolean visible){this(dimension,entityId,removed,disguise,name,hasName,glow,health,maxHealth,showHealth,visual,visible,true);}
    public ClientboundEntityProjectionPayload(ResourceLocation dimension,UUID entityId,boolean removed,String disguise,String name,boolean hasName,byte glow,double health,double maxHealth,boolean showHealth){this(dimension,entityId,removed,disguise,name,hasName,glow,health,maxHealth,showHealth,null,true);}
    public static final Type<ClientboundEntityProjectionPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "entity_projection"));
    public static final StreamCodec<FriendlyByteBuf, ClientboundEntityProjectionPayload> STREAM_CODEC = StreamCodec.of(
            (b, p) -> {
                b.writeResourceLocation(p.dimension); b.writeUUID(p.entityId); b.writeBoolean(p.removed);
                b.writeUtf(p.disguise, 128); b.writeUtf(p.name, 512); b.writeBoolean(p.hasName); b.writeByte(p.glow);
                b.writeDouble(p.health); b.writeDouble(p.maxHealth); b.writeBoolean(p.showHealth);
                b.writeBoolean(p.visual!=null);if(p.visual!=null)b.writeUtf(com.reality.common.creator.schema.CreatorJson.JSON.toJson(p.visual),MAX_VISUAL_JSON);b.writeBoolean(p.visible);b.writeBoolean(p.interactable);
                b.writeBoolean(p.sharedBody.custom());if(p.sharedBody.custom()){b.writeDouble(p.sharedBody.width());b.writeDouble(p.sharedBody.height());}
                b.writeBoolean(p.visualAsset!=null);if(p.visualAsset!=null)b.writeUtf(com.reality.common.creator.schema.CreatorJson.JSON.toJson(p.visualAsset),MAX_ASSET_JSON);b.writeBoolean(p.passable);
            },
            b -> new ClientboundEntityProjectionPayload(b.readResourceLocation(), b.readUUID(), b.readBoolean(),
                    b.readUtf(128), b.readUtf(512), b.readBoolean(), b.readByte(),
                    b.readDouble(), b.readDouble(), b.readBoolean(),b.readBoolean()?com.reality.common.creator.schema.CreatorJson.JSON.fromJson(b.readUtf(MAX_VISUAL_JSON),com.reality.core.creator.content.EntityBlueprint.Visual.class):null,b.readBoolean(),b.readBoolean(),b.readBoolean()?new EntityBlueprint.SharedBody("custom",b.readDouble(),b.readDouble()):EntityBlueprint.SharedBody.inherit(),b.readBoolean()?com.reality.common.creator.schema.CreatorJson.JSON.fromJson(b.readUtf(MAX_ASSET_JSON),VisualAssetReference.class):null,b.readBoolean()));
    public ClientboundEntityProjectionPayload {
        sharedBody=sharedBody==null?EntityBlueprint.SharedBody.inherit():sharedBody;
        if(visualAsset!=null&&!visualAsset.kind("entity"))throw new IllegalArgumentException("生物投影只接受生物主体贴图");
        if(removed||!visible)visualAsset=null;
        if (!Double.isFinite(health) || !Double.isFinite(maxHealth) || health < 0 || maxHealth <= 0
                || glow < 0 || glow > 2) throw new IllegalArgumentException("Invalid entity projection");
    }
    public static void handle(ClientboundEntityProjectionPayload p, IPayloadContext context) {
        context.enqueueWork(() -> ClientEntityProjectionCache.accept(p));
    }
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
