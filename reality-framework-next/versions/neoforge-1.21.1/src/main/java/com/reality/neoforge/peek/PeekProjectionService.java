package com.reality.neoforge.peek;

import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.media.CanvasPeek;
import com.reality.core.creator.trigger.CanvasBudgetView;

import com.reality.neoforge.entity.*;
import com.reality.neoforge.item.blueprint.*;
import com.reality.neoforge.network.peek.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.*;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;

/** Every query reauthorises the actual published stage. Reads never load chunks or execute events. */
public final class PeekProjectionService {
    private static final Map<ServerPlayer,Long> REQUESTED=new WeakHashMap<>();
    public record Source(CanvasPeek profile,String identity){}
    public static Source source(ServerPlayer player,PeekRequestPayload request){
        if(player.isRemoved()||!player.isAlive()||player.isSpectator())return null;
        if(request.source()<2){
            var stack=request.source()==0?player.getMainHandItem():player.getOffhandItem();
            if(stack.getItem() instanceof com.reality.neoforge.item.animation.TimepieceItem&&!com.reality.neoforge.item.animation.TimepieceItem.isOpen(stack))return null;
            var d=BlueprintItem.definition(stack,player.level()).orElse(null);if(d==null)return null;
            var selected=d.resolve(new BlueprintContext(stack,player.level(),player,d.references()));var peek=selected.capabilities().peek();
            return peek==null?null:new Source(peek,d.id()+":"+selected.stateId()+":"+d.hashCode());
        }
        var pos=request.position();var level=player.serverLevel();
        if(pos.distToCenterSqr(player.position())>32*32||!level.hasChunkAt(pos)||!com.reality.neoforge.creator.building.BuildingSceneService.nativeVisible(player,pos))return null;
        if(!(level.getBlockEntity(pos) instanceof BlueprintBlockEntity block))return NativePeekWindows.source(player,pos);
        var d=BlueprintBlockOverrides.preview(block).orElse(null);if(d==null)return null;var selected=d.canvas().resolve("","",block.context(player,d));var peek=selected.capabilities().peek();
        return peek==null?null:new Source(peek,pos.asLong()+":"+d.id()+":"+selected.stateId()+":"+d.hashCode());
    }
    public static PeekProjectionPayload project(ServerPlayer player,PeekRequestPayload request){
        var source=source(player,request);String dimension=player.level().dimension().location().toString();
        if(source==null)return new PeekProjectionPayload(request.token(),dimension,"",null,Map.of(),Map.of());
        var level=player.serverLevel();int distance=Math.min(256,(player.server.getPlayerList().getViewDistance()+1)*16);double squared=(double)distance*distance;
        var blocks=new LinkedHashMap<Long,Integer>();var entities=new LinkedHashMap<UUID,PeekProjectionPayload.Visual>();
        var textures=new LinkedHashMap<Long,VisualAssetReference>();
        var items=new LinkedHashMap<UUID,PeekProjectionPayload.ItemVisual>();
        var players=new LinkedHashMap<UUID,PeekProjectionPayload.PlayerVisual>();
        var buildings=com.reality.neoforge.creator.building.BuildingSceneService.peekView(player,source.profile());
        for(var pos:new LinkedHashSet<>(request.blocks())){
            if(pos.distToCenterSqr(player.position())>squared||!level.hasChunkAt(pos))continue;
            var actual=level.getBlockState(pos);
            if(buildings.differs()){
                var alternate=buildings.at(pos,actual);
                if(alternate.getBlock()!=actual.getBlock()){blocks.put(pos.asLong(),Block.getId(alternate));continue;}
            }
            if(level.getBlockEntity(pos) instanceof BlueprintBlockEntity block){
                var d=BlueprintBlockOverrides.preview(block).orElse(null);
                if(d==null){blocks.put(pos.asLong(),Block.getId(Blocks.BARRIER.defaultBlockState()));continue;}
                var selected=d.canvas().resolve("","",source.profile().view(block.context(player,d)));
                boolean visible=d.properties(selected).visible();
                var state=visible?BlueprintBlock.visual(selected):Blocks.AIR.defaultBlockState();
                blocks.put(pos.asLong(),Block.getId(state));
                if(visible&&selected.visualAsset()!=null)textures.put(pos.asLong(),selected.visualAsset());
            }
            else blocks.put(pos.asLong(),Block.getId(level.getBlockState(pos)));
        }
        if(request.source()==2){blocks.put(request.position().asLong(),Block.getId(Blocks.AIR.defaultBlockState()));textures.remove(request.position().asLong());}
        var overrides=source.profile().overrides();
        for(var id:new LinkedHashSet<>(request.entities()))if(level.getEntity(id) instanceof LivingEntity entity&&!(entity instanceof Player)&&entity.distanceToSqr(player)<=squared){
            var selected=BlueprintEntityRuntime.preview(entity,player,overrides);
            if(selected!=null)entities.put(id,new PeekProjectionPayload.Visual(selected.selected().appearance(),selected.properties().visible(),selected.properties().visual(),selected.selected().visualAsset(),equipment(player,entity,source.profile())));
            else entities.put(id,new PeekProjectionPayload.Visual(EntityRealityService.previewAppearance(entity,player,overrides),true,null,null,equipment(player,entity,source.profile())));
        }
        for(var id:new LinkedHashSet<>(request.entities()))if(level.getEntity(id) instanceof net.minecraft.world.entity.item.ItemEntity entity&&entity.distanceToSqr(player)<=squared){
            items.put(id,item(player,entity.getItem(),source.profile(),ItemBlueprint.Form.GROUND));
        }
        for(var id:new LinkedHashSet<>(request.entities()))if(level.getEntity(id) instanceof ServerPlayer target&&target.distanceToSqr(player)<=squared)players.put(id,new PeekProjectionPayload.PlayerVisual(com.reality.neoforge.creator.player.PlayerViewTracker.supported(player,com.reality.neoforge.creator.player.PlayerViewTracker.preview(player,target,source.profile())),equipment(player,target,source.profile())));
        var result=new PeekProjectionPayload(request.token(),dimension,source.identity(),source.profile(),blocks,entities,textures,items,players);
        if(com.reality.common.creator.schema.CreatorJson.JSON.toJson(result).length()>196608)throw new IllegalArgumentException("窥视显示超过单次同步容量，请减少同屏显示的数值标签");
        return result;
    }
    private static PeekProjectionPayload.ItemVisual item(ServerPlayer player,net.minecraft.world.item.ItemStack stack,CanvasPeek profile,ItemBlueprint.Form form){
        var definition=BlueprintItem.definition(stack,player.level()).orElse(null);
        if(definition==null){String id=net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();return new PeekProjectionPayload.ItemVisual(id,id,null);}
        var canvas=CanvasBudgetView.canvas(definition,form);var input=new BlueprintContext(stack,player.level(),player,canvas==null?definition.references():canvas.references()).withForm(form);var selected=definition.resolve(profile.view(input),form);
        return new PeekProjectionPayload.ItemVisual(selected.appearance(),selected.handAppearance(),selected.visualAsset());
    }
    private static Map<String,PeekProjectionPayload.ItemVisual> equipment(ServerPlayer player,LivingEntity entity,CanvasPeek profile){
        var result=new LinkedHashMap<String,PeekProjectionPayload.ItemVisual>();
        for(var slot:net.minecraft.world.entity.EquipmentSlot.values()){var stack=entity.getItemBySlot(slot);if(!stack.isEmpty()&&BlueprintItem.id(stack).isPresent())result.put(slot.getName(),item(player,stack,profile,ItemBlueprint.Form.HELD));}
        return result;
    }
    public static void request(ServerPlayer player,PeekRequestPayload request){
        long now=player.serverLevel().getGameTime();Long previous=REQUESTED.putIfAbsent(player,now);if(previous!=null&&now-previous<10)return;REQUESTED.put(player,now);
        try{PacketDistributor.sendToPlayer(player,project(player,request));}
        catch(RuntimeException invalid){PacketDistributor.sendToPlayer(player,new PeekProjectionPayload(request.token(),player.level().dimension().location().toString(),"",null,Map.of(),Map.of()));com.reality.neoforge.RealityMod.LOGGER.debug("Peek projection rejected for {}",player.getUUID(),invalid);}
    }
    private PeekProjectionService(){}
}
