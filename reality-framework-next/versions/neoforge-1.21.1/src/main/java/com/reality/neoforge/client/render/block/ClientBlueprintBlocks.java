package com.reality.neoforge.client.render.block;

import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.core.creator.content.BlockBlueprint;
import com.reality.core.creator.content.BlockResolutionCache;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasBudgetView;
import com.reality.core.variable.VariableDomain;
import com.reality.neoforge.item.blueprint.*;
import com.reality.neoforge.client.state.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
/** Main-thread dependency index; chunk mesh workers only read the precomputed concurrent map. */
@EventBusSubscriber(modid="reality",value=Dist.CLIENT)
public final class ClientBlueprintBlocks {
    private static final Map<BlockPos,BlueprintBlockEntity> LOADED=new HashMap<>();
    private static final Map<String,Set<BlockPos>> DEPENDENTS=new HashMap<>();
    private static final Map<BlockPos,Set<String>> REFERENCES=new HashMap<>();
    private record Visual(BlockState state,VisualAssetReference texture){}
    private static final Map<BlockPos,Visual> VISUALS=new ConcurrentHashMap<>();
    private static final Set<BlockPos> PENDING=new LinkedHashSet<>();
    private static final Map<BlockPos,com.reality.neoforge.network.creator.BlockBudgetViewPayload> BUDGET_VIEWS=new HashMap<>();
    public static void budgetView(com.reality.neoforge.network.creator.BlockBudgetViewPayload value){checkWorld();var level=Minecraft.getInstance().level;var pos=BlockPos.of(value.position());if(level==null||!level.dimension().location().toString().equals(value.dimension())||!level.hasChunkAt(pos))return;if(BUDGET_VIEWS.size()>=16384&&!BUDGET_VIEWS.containsKey(pos))return;BUDGET_VIEWS.put(pos,value);PENDING.add(pos);}
    public static ItemBlueprint.Resolved selectedBudget(BlueprintBlockEntity block,BlockBlueprint definition){var view=BUDGET_VIEWS.get(block.getBlockPos());return view!=null&&view.source().equals(block.budgetViewSource())&&view.flow().equals(definition.id())?CanvasBudgetView.selected(definition.canvas(),view.node()):CanvasBudgetView.pending();}
    private static final BlockResolutionCache CACHE=new BlockResolutionCache(128,64);
    private static final Map<Long,Set<BlockPos>> CHUNKS=new HashMap<>();
    private static BlockPos peekCenter;
    private static int peekDistance;
    private static List<BlockPos> peekPositions=List.of();
    private static long processed,nanos,maxBatchNanos;
    private static Object world;
    static {ClientObserverStateCache.getInstance().addListener((id,oldValue,newValue)->changed(VariableDomain.PLAYER,id.toString()));}
    public static String stats(){return "loaded="+LOADED.size()+", pending="+PENDING.size()+", evaluations="+CACHE.evaluations()+", cacheHits="+CACHE.hits()+", cached="+CACHE.size()+", processed="+processed+", updateMs="+(nanos/1_000_000d)+", maxBatchMs="+(maxBatchNanos/1_000_000d);}
    public static BlockState visual(BlockPos pos){var visual=VISUALS.get(pos);return visual==null?null:visual.state();}
    public static VisualAssetReference texture(BlockPos pos,BlockState target){
        var visual=VISUALS.get(pos);return visual!=null&&visual.state().getBlock()==target.getBlock()?visual.texture():null;
    }
    public static boolean hasAnyVisuals(){return !VISUALS.isEmpty();}
    /** Main-thread, loaded-only query for bounded alternate-view batches; never discovers/loads chunks. */
    public static List<BlockPos> peekPositions(BlockPos center,int distance){
        checkWorld();if(center.equals(peekCenter)&&distance==peekDistance)return peekPositions;
        var result=new ArrayList<BlockPos>();int radius=(distance+15)/16;int cx=center.getX()>>4,cz=center.getZ()>>4;
        for(int x=cx-radius;x<=cx+radius;x++)for(int z=cz-radius;z<=cz+radius;z++)for(var pos:CHUNKS.getOrDefault(net.minecraft.world.level.ChunkPos.asLong(x,z),Set.of()))if(pos.distSqr(center)<=(double)distance*distance)result.add(pos);
        result.sort(Comparator.comparingDouble(center::distSqr));peekCenter=center.immutable();peekDistance=distance;peekPositions=List.copyOf(result);return peekPositions;
    }
    public static void track(BlueprintBlockEntity block){checkWorld();var pos=block.getBlockPos().immutable();LOADED.put(pos,block);if(CHUNKS.computeIfAbsent(net.minecraft.world.level.ChunkPos.asLong(pos),k->new HashSet<>()).add(pos))invalidatePeekPositions();index(block);PENDING.add(pos);}
    public static void untrack(BlueprintBlockEntity block){var pos=block.getBlockPos();if(LOADED.get(pos)!=block)return;BlueprintBlockEntityRenderer.forget(block);LOADED.remove(pos);PENDING.remove(pos);BUDGET_VIEWS.remove(pos);VISUALS.remove(pos);removeIndex(pos);com.reality.neoforge.client.resource.ClientPublishedItemAssets.blockDefinitionChanged(pos,null);long key=net.minecraft.world.level.ChunkPos.asLong(pos);var members=CHUNKS.get(key);if(members!=null){members.remove(pos);if(members.isEmpty())CHUNKS.remove(key);}invalidatePeekPositions();}
    private static void invalidatePeekPositions(){peekCenter=null;peekPositions=List.of();}
    private static void removeIndex(BlockPos pos){for(var key:REFERENCES.getOrDefault(pos,Set.of())){var set=DEPENDENTS.get(key);if(set!=null){set.remove(pos);if(set.isEmpty())DEPENDENTS.remove(key);}}REFERENCES.remove(pos);}
    private static void index(BlueprintBlockEntity block){var pos=block.getBlockPos();removeIndex(pos);var refs=new HashSet<String>();var definition=block.definition().orElse(null);com.reality.neoforge.client.resource.ClientPublishedItemAssets.blockDefinitionChanged(pos,definition);if(definition!=null)for(var r:definition.canvas().references())if(r.kind()==StudioDataInput.Kind.VARIABLE&&r.source()!=VariableDomain.BLOCK&&r.source()!=VariableDomain.ITEM)refs.add(r.source()+":"+r.key());REFERENCES.put(pos,refs);for(String key:refs)DEPENDENTS.computeIfAbsent(key,k->new HashSet<>()).add(pos);}
    public static void changed(VariableDomain domain,String id){PENDING.addAll(DEPENDENTS.getOrDefault(domain+":"+id,Set.of()));}
    public static void definitionsChanged(){CACHE.clear();for(var b:LOADED.values())index(b);PENDING.addAll(LOADED.keySet());}
    public static void assetsUnavailable(){for(var entry:VISUALS.entrySet())if(entry.getValue().texture()!=null)com.reality.neoforge.client.refresh.BlockVisualRefreshService.getInstance().enqueueBlockChange(entry.getKey());}
    public static void relightChunk(int x,int z){for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++)for(var pos:CHUNKS.getOrDefault(net.minecraft.world.level.ChunkPos.asLong(x+dx,z+dz),Set.of()))NativeVisualLighting.enqueue(pos);}
    public static void clear(){NativeVisualLighting.clear();BlueprintBlockEntityRenderer.clear();LOADED.clear();DEPENDENTS.clear();REFERENCES.clear();VISUALS.clear();PENDING.clear();BUDGET_VIEWS.clear();CACHE.clear();CHUNKS.clear();com.reality.neoforge.client.resource.ClientPublishedItemAssets.clearBlocks();invalidatePeekPositions();processed=0;nanos=0;maxBatchNanos=0;world=null;}
    private static void checkWorld(){var current=Minecraft.getInstance().level;if(current!=world){clear();com.reality.neoforge.client.refresh.BlockVisualRefreshService.getInstance().clear();world=current;}}
    /** Align lifecycle before the legacy rule bridge queues relighting for a new client world. */
    public static void syncLevel(){checkWorld();}
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){checkWorld();var mc=Minecraft.getInstance();if(mc.level==null||mc.player==null)return;
        if(PENDING.isEmpty()){NativeVisualLighting.process();return;}long start=System.nanoTime();
        var iterator=PENDING.iterator();for(int budget=0;budget<256&&iterator.hasNext()&&(budget==0||System.nanoTime()-start<2_000_000);budget++){
            processed++;var pos=iterator.next();iterator.remove();var block=LOADED.get(pos);if(block==null||block.isRemoved())continue;var d=block.definition().orElse(null);BlockState state=Blocks.BARRIER.defaultBlockState();
            VisualAssetReference texture=null;
            if(d!=null){var selected=CanvasBudgetView.serverSelected(d.canvas())?selectedBudget(block,d):CACHE.resolve(d,block.context(mc.player,d));boolean visible=d.properties(selected).visible();state=visible?BlueprintBlock.visual(selected):Blocks.AIR.defaultBlockState();if(visible)texture=selected.visualAsset();}
            var visual=new Visual(state,texture);var previous=VISUALS.put(pos,visual);
            if(!Objects.equals(previous,visual))com.reality.neoforge.client.refresh.BlockVisualRefreshService.getInstance().enqueueBlockChange(pos);
            if(previous==null||!Objects.equals(previous.state(),state))NativeVisualLighting.changed(pos,previous==null?null:previous.state(),state);
        }
        long elapsed=System.nanoTime()-start;nanos+=elapsed;maxBatchNanos=Math.max(maxBatchNanos,elapsed);
        NativeVisualLighting.process();
    }
    @SubscribeEvent public static void unload(net.neoforged.neoforge.event.level.ChunkEvent.Unload event){if(event.getLevel()!=Minecraft.getInstance().level)return;var chunk=event.getChunk().getPos();for(var pos:List.copyOf(CHUNKS.getOrDefault(chunk.toLong(),Set.of()))){var b=LOADED.get(pos);if(b!=null)untrack(b);}}
}
