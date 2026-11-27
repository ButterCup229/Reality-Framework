package com.reality.neoforge.item.blueprint;

import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.graph.CanvasRandomContext;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.*;
import com.reality.core.holder.VariableChangeJournal;
import com.reality.core.variable.VariableDomain;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.creator.building.BuildingSceneService;
import com.reality.neoforge.creator.content.ContentApplicationEffects;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Main-thread, change-driven storage discovery. Only indexed physical sources are evaluated.
 * Each source/player/program owns its timer and is revalidated before effect commit. */
@EventBusSubscriber(modid="reality")
public final class ItemAreaRuntime {
    private static final CanvasEffectEngine EFFECTS=new CanvasEffectEngine();
    private static final Set<BlockEntity> containers=Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Set<BlockEntity> dirty=new LinkedHashSet<>();
    private static final Map<ItemStack,Source> sources=new IdentityHashMap<>();
    private static List<Source> evaluation=List.of();
    private static boolean indexChanged;
    private static int cursor;
    private static Object generation;
    private static BlockEntity scanning;
    private static int slot;
    private record Lane(UUID program,UUID player){}
    private static final class Source {
        final UUID token=UUID.randomUUID();
        final ItemStack stack;
        final ServerLevel level;
        final Supplier<Vec3> position;
        final BooleanSupplier current;
        final boolean container;
        final Map<Lane,CanvasConditionalInterval.State> clocks=new HashMap<>();
        ItemBlueprint definition;
        long warning;
        Source(ItemStack stack,ServerLevel level,Supplier<Vec3> position,BooleanSupplier current,boolean container){
            this.stack=stack;this.level=level;this.position=position;this.current=current;this.container=container;
        }
    }
    public static void containerChanged(BlockEntity block){
        if(block instanceof Container&&block.getLevel() instanceof ServerLevel level){
            if(!level.getServer().isSameThread()){level.getServer().execute(()->containerChanged(block));return;}
            containers.add(block);dirty.add(block);
        }
    }
    @SubscribeEvent public static void loaded(ChunkEvent.Load event){
        if(event.getLevel() instanceof ServerLevel&&event.getChunk() instanceof LevelChunk chunk)
            chunk.getBlockEntities().values().forEach(ItemAreaRuntime::containerChanged);
    }
    @SubscribeEvent public static void unloaded(ChunkEvent.Unload event){
        if(event.getChunk() instanceof LevelChunk chunk)for(var block:chunk.getBlockEntities().values()){containers.remove(block);dirty.remove(block);}
    }
    @SubscribeEvent public static void stopped(ServerStoppedEvent event){clear();}
    public static void resetApplications(){sources.clear();evaluation=List.of();indexChanged=false;cursor=0;generation=null;dirty.addAll(containers);ItemAreaVisibility.clear();}
    static void clear(){containers.clear();dirty.clear();sources.clear();evaluation=List.of();indexChanged=false;cursor=0;generation=null;scanning=null;slot=0;ItemAreaVisibility.clear();}
    private static boolean loaded(BlockEntity block){
        if(block.isRemoved()||!(block.getLevel() instanceof ServerLevel level))return false;
        var pos=block.getBlockPos();var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        return chunk!=null&&chunk.getBlockEntity(pos)==block;
    }
    public static void carried(ItemStack stack,Entity carrier){
        if(carrier==null||!(carrier.level() instanceof ServerLevel level)||indexed(stack))return;
        if(BlueprintItem.definition(stack,level).filter(d->!d.areas().isEmpty()).isEmpty())return;
        sources.put(stack,new Source(stack,level,carrier::position,()->owns(carrier,stack),false));
        indexChanged=true;
    }
    private static boolean indexed(ItemStack stack){
        var existing=sources.get(stack);
        if(existing==null)return false;
        if(existing.current.getAsBoolean())return true;
        sources.remove(stack);indexChanged=true;
        return false;
    }
    private static boolean owns(Entity carrier,ItemStack stack){
        if(carrier.isRemoved())return false;
        if(carrier instanceof ItemEntity item)return item.getItem()==stack;
        if(carrier instanceof Player player){
            for(int i=0;i<player.getInventory().getContainerSize();i++)if(player.getInventory().getItem(i)==stack)return true;
            return player.containerMenu.getCarried()==stack;
        }
        if(carrier instanceof LivingEntity living)for(var slot:net.minecraft.world.entity.EquipmentSlot.values())if(living.getItemBySlot(slot)==stack)return true;
        return false;
    }
    private static void discover(MinecraftServer server){
        var next=CreatorWorkbenchService.itemAreaGeneration(server);
        if(next!=generation){generation=next;dirty.addAll(containers);}
        long deadline=System.nanoTime()+2_000_000L;
        for(int remaining=512;remaining>0&&System.nanoTime()<deadline;remaining--){
            if(scanning==null){if(dirty.isEmpty())break;var iterator=dirty.iterator();scanning=iterator.next();iterator.remove();slot=0;}
            if(!loaded(scanning)){containers.remove(scanning);scanning=null;continue;}
            var inventory=(Container)scanning;
            if(slot>=inventory.getContainerSize()){scanning=null;continue;}
            int index=slot++;var stack=inventory.getItem(index);
            if(stack.isEmpty()||indexed(stack)||BlueprintItem.definition(stack,scanning.getLevel()).filter(d->!d.areas().isEmpty()).isEmpty())continue;
            var block=scanning;var level=(ServerLevel)block.getLevel();
            sources.put(stack,new Source(stack,level,()->Vec3.atCenterOf(block.getBlockPos()),()->loaded(block)&&index<inventory.getContainerSize()&&inventory.getItem(index)==stack,true));
            indexChanged=true;
        }
    }
    @SubscribeEvent public static void tick(ServerTickEvent.Post event){tick(event.getServer());}
    static void tick(MinecraftServer server){
        indexChanged|=sources.entrySet().removeIf(entry->entry.getValue().level.getServer()!=server||entry.getKey().isEmpty()||!entry.getValue().current.getAsBoolean());
        discover(server);ItemAreaVisibility.begin(server);
        if(indexChanged){evaluation=List.copyOf(sources.values());cursor=evaluation.isEmpty()?0:cursor%evaluation.size();indexChanged=false;}
        long now=server.overworld().getGameTime();
        long deadline=System.nanoTime()+4_000_000L;
        for(int visited=0;visited<evaluation.size()&&System.nanoTime()<deadline;visited++){
            var source=evaluation.get(cursor);cursor=(cursor+1)%evaluation.size();
            if(sources.get(source.stack)!=source||!source.current.getAsBoolean())continue;
            try{evaluate(source,now);}catch(RuntimeException failure){
                if(now-source.warning>=100){source.warning=now;RealityMod.LOGGER.warn("物品范围效果未执行，原物品保留：{}",failure.toString());}
            }
        }
        ItemAreaVisibility.finish(server);
    }
    private static void evaluate(Source source,long now){
        var definition=BlueprintItem.definition(source.stack,source.level).orElse(null);
        if(definition==null||definition.areas().isEmpty()||source.stack.getCount()!=1&&definition.requiresIndividual()){source.clocks.clear();return;}
        if(definition!=source.definition){source.definition=definition;source.clocks.clear();}
        var position=source.position.get();var origin=new CanvasRegion.Position(position.x,position.y,position.z,source.level.dimension().location().toString());
        var seen=new HashSet<Lane>();
        for(var player:source.level.getServer().getPlayerList().getPlayers()){
            if(player.level()!=source.level||player.isRemoved()||player.isSpectator())continue;
            for(var program:definition.events()){
                if(program.id()==null)continue;var area=definition.areas().get(program.id());if(area==null)continue;
                if(player.position().distanceTo(position)>area.radius())continue;
                var block=BlockPos.containing(position);
                if(area.scope().equals("building")&&!BuildingSceneService.areaSelected(player,area.building(),area.card(),block))continue;
                if(area.scope().equals("view")){
                    if(source.container&&!BuildingSceneService.nativeVisible(player,block))continue;
                    if(!ItemAreaVisibility.visible(player,source.token,position))continue;
                }
                var context=new ItemAreaContext(source.stack,source.level,player,origin,program.references());
                var selected=definition.resolve(new BlueprintContext(source.stack,source.level,player,definition.references()));
                boolean open=program.owner().equals(selected.stateId())&&program.acceptsTime(source.level.getDayTime())&&program.reachesTrigger(context);
                var lane=new Lane(program.id(),player.getUUID());seen.add(lane);
                var step=CanvasConditionalInterval.sample(open,now,area.period(program),source.clocks.get(lane));
                source.clocks.put(lane,step.next());
                if(!step.fire())continue;
                var effects=program.evaluate(new CanvasRandomContext.Batch().wrap(context));
                var mod=RealityMod.getInstance();
                var holders=ContentApplicationEffects.holders(definition.id(),subject->{
                    if(subject.domain()==VariableDomain.WORLD)return mod.getHolderBridge().ofLevel(source.level);
                    return subject.domain()==VariableDomain.PLAYER&&subject.role()==StudioDataInput.Role.TARGET?mod.getHolderBridge().ofPlayer(player):null;
                });
                var writes=EFFECTS.planEffectsForSubjects(effects,holders,mod.getPlayerStateManager().getVariableRegistry()::find);
                if(!source.current.getAsBoolean()||BlueprintItem.definition(source.stack,source.level).orElse(null)!=definition)continue;
                try(var journal=VariableChangeJournal.batch()){EFFECTS.apply(writes);journal.commit();}
            }
        }
        source.clocks.keySet().retainAll(seen);
    }
    private ItemAreaRuntime(){}
}
