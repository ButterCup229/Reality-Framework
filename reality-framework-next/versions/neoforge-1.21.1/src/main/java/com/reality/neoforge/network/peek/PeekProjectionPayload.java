package com.reality.neoforge.network.peek;

import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.media.CanvasPeek;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.*;

/** Server-resolved visual data only. No behaviour, health, AI or private holder snapshots. */
public record PeekProjectionPayload(int token,String dimension,String identity,CanvasPeek profile,Map<Long,Integer> blocks,Map<UUID,Visual> entities,Map<Long,VisualAssetReference> textures,Map<UUID,ItemVisual> items,Map<UUID,PlayerVisual> players) implements CustomPacketPayload {
    public PeekProjectionPayload(int token,String dimension,String identity,CanvasPeek profile,Map<Long,Integer> blocks,Map<UUID,Visual> entities,Map<Long,VisualAssetReference> textures){this(token,dimension,identity,profile,blocks,entities,textures,Map.of(),Map.of());}
    public record PlayerVisual(List<com.reality.neoforge.network.entity.ClientboundPlayerViewPayload.Entry> entries,Map<String,ItemVisual> equipment){public PlayerVisual{entries=List.copyOf(entries);equipment=PeekProjectionPayload.equipment(equipment);if(entries.size()>64)throw new IllegalArgumentException("窥视玩家显示过多");}}
    public record ItemVisual(String appearance,String handAppearance,VisualAssetReference asset){
        public ItemVisual{com.reality.core.rule.model.TargetKey.parse(appearance);com.reality.core.rule.model.TargetKey.parse(handAppearance);if(asset!=null&&!asset.kind("item")&&!asset.kind("block"))throw new IllegalArgumentException("窥视物品素材类别无效");}
        public ItemBlueprint.Resolved resolved(){return new ItemBlueprint.Resolved(null,"","",appearance,"",ItemBlueprint.Capabilities.empty(),List.of(),handAppearance,asset);}
    }
    public record Visual(String appearance,boolean visible,EntityBlueprint.Visual details,VisualAssetReference visualAsset,Map<String,ItemVisual> equipment){
        public Visual(String appearance,boolean visible,EntityBlueprint.Visual details,VisualAssetReference visualAsset){this(appearance,visible,details,visualAsset,Map.of());}
        public Visual(String appearance,boolean visible,EntityBlueprint.Visual details){this(appearance,visible,details,null);}
        public Visual{
            Objects.requireNonNull(appearance);
            equipment=PeekProjectionPayload.equipment(equipment);
            if(visualAsset!=null&&!visualAsset.kind("entity"))throw new IllegalArgumentException("窥视生物只接受生物主体贴图");
            if(!visible)visualAsset=null;
        }
    }
    private static Map<String,ItemVisual> equipment(Map<String,ItemVisual> value){var result=value==null?Map.<String,ItemVisual>of():Map.copyOf(value);if(!Set.of("head","chest","legs","feet","mainhand","offhand","body").containsAll(result.keySet()))throw new IllegalArgumentException("窥视装备槽位无效");return result;}
    public static final Type<PeekProjectionPayload> TYPE=new Type<>(ResourceLocation.parse("reality:peek_projection"));
    public static final StreamCodec<FriendlyByteBuf,PeekProjectionPayload> CODEC=StreamCodec.of((b,p)->b.writeUtf(com.reality.common.creator.schema.CreatorJson.JSON.toJson(p),196608),b->com.reality.common.creator.schema.CreatorJson.JSON.fromJson(b.readUtf(196608),PeekProjectionPayload.class));
    public PeekProjectionPayload(int token,String dimension,String identity,CanvasPeek profile,Map<Long,Integer> blocks,Map<UUID,Visual> entities){this(token,dimension,identity,profile,blocks,entities,Map.of());}
    public PeekProjectionPayload{
        Objects.requireNonNull(dimension);Objects.requireNonNull(identity);
        blocks=Map.copyOf(blocks);entities=Map.copyOf(entities);textures=textures==null?Map.of():Map.copyOf(textures);
        items=items==null?Map.of():Map.copyOf(items);
        players=players==null?Map.of():Map.copyOf(players);
        if(blocks.size()>257||entities.size()+items.size()+players.size()>64||textures.size()>257)throw new IllegalArgumentException("窥视投影过大");
        if(!blocks.keySet().containsAll(textures.keySet()))throw new IllegalArgumentException("窥视贴图缺少对应方块投影");
        if(textures.values().stream().anyMatch(ref->!ref.kind("block")))throw new IllegalArgumentException("窥视方块只接受方块贴图");
    }
    public static void handle(PeekProjectionPayload p,IPayloadContext c){c.enqueueWork(()->com.reality.neoforge.client.peek.PublishedPeek.accept(p));}
    public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
