package com.reality.neoforge.item.blueprint;

import com.reality.common.creator.trigger.CanvasChangeQueue;
import com.reality.common.creator.trigger.CanvasChangeSubscriptions;
import com.reality.common.creator.trigger.CanvasEventSubjects;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.reality.core.holder.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.creator.rule.ExternalRuleService;
import com.reality.neoforge.holder.NeoForgeItemStackVariableHolder;
import com.reality.neoforge.holder.TemporaryModifierData;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import java.lang.ref.WeakReference;
import java.util.*;

/** Loaded physical items subscribe to the same causal queue as world/player rules. */
public final class BlueprintChangeRuntime {
    private static final int MAX_ITEMS=16_384;
    private static final CanvasChangeSubscriptions<Registration> INDEX=new CanvasChangeSubscriptions<>();
    private static final Map<ItemStack,Registration> INSTANCES=new WeakHashMap<>();
    private static long captures,lastPrune=Long.MIN_VALUE;
    private static final class Registration {
        final WeakReference<ItemStack> stack;final WeakReference<Entity> carrier;
        final UUID player;final String identity;final ItemBlueprint definition;final ItemBlueprint.Form form;
        final List<CanvasEventProgram> programs;final List<StudioDataInput> references;
        CustomData components;long nextExpiry=Long.MAX_VALUE,warning=Long.MIN_VALUE/2,lastObserved;
        Registration(ItemStack stack,Entity carrier,ServerPlayer player,String identity,ItemBlueprint definition,ItemBlueprint.Form form,List<CanvasEventProgram> programs){
            this.stack=new WeakReference<>(stack);this.carrier=new WeakReference<>(carrier);this.player=player==null?null:player.getUUID();
            this.identity=identity;this.definition=definition;this.form=form;this.programs=programs;
            lastObserved=carrier.level().getGameTime();
            var refs=new LinkedHashSet<>(definition.references(form));programs.forEach(p->refs.addAll(p.references()));references=List.copyOf(refs);
        }
    }
    public static boolean active(){return !INDEX.isEmpty();}
    public static long captures(){return captures;}
    private static CanvasChangeQueue.Key key(Registration r,CanvasEventProgram p){return BlueprintEventTransaction.key(p,r.identity,r.player,null);}
    public static void clear(){INDEX.clear();INSTANCES.clear();captures=0;lastPrune=Long.MIN_VALUE;}
    /** Existing inventory/entity ticks maintain identity only; no graph walk or numeric snapshot while idle. */
    public static void observe(ItemStack stack,Entity carrier,ServerPlayer player,ItemBlueprint definition,ItemBlueprint.Form form){
        if(!ExternalRuleService.changeRuntimeAvailable())return;
        try{observeChecked(stack,carrier,player,definition,form);}catch(RuntimeException error){ExternalRuleService.failChangeRuntime(error);}
    }
    private static void observeChecked(ItemStack stack,Entity carrier,ServerPlayer player,ItemBlueprint definition,ItemBlueprint.Form form){
        if(carrier==null||carrier.level().isClientSide())return;
        var previous=INSTANCES.get(stack);
        if(previous!=null&&previous.definition==definition&&previous.carrier.get()==carrier
                &&Objects.equals(previous.player,player==null?null:player.getUUID())&&previous.form==form){long now=carrier.level().getGameTime();expire(previous,stack,now-previous.lastObserved>1||now<previous.lastObserved);previous.lastObserved=now;return;}
        if(previous!=null){INDEX.remove(previous);INSTANCES.remove(stack);}
        if(!carrying(stack,carrier)){ExternalRuleService.refreshChangeListener();return;}
        var programs=definition.events().stream().filter(p->p.changeWatch()!=null&&definition.automaticAllowed(p,form)).toList();
        if(programs.isEmpty()){ExternalRuleService.refreshChangeListener();return;}
        if(!BlueprintStacks.prepareRuntime(stack,definition,carrier.level(),player))return;
        var holder=RealityMod.getInstance().getHolderBridge().ofItemStack(stack);if(holder==null)return;
        if(INDEX.size()>=MAX_ITEMS){prune(carrier.level().getGameTime(),true);if(INDEX.size()>=MAX_ITEMS)throw new IllegalStateException("已加载数值监听物品超过安全容量，请减少同时活动的独立物品");}
        var registration=new Registration(stack,carrier,player,holder.holderId(),definition,form,programs);
        // A fresh load, re-publication or transfer is not a historical expiry event.
        expire(registration,stack,true);
        var keys=new LinkedHashSet<CanvasChangeSubscriptions.Key>();
        for(var program:programs){var watch=program.changeWatch();
            if(watch.all()){
                keys.add(new CanvasChangeSubscriptions.Key(HolderType.ITEM,registration.identity,null));
                keys.add(new CanvasChangeSubscriptions.Key(HolderType.WORLD,null,null));
                if(player!=null)keys.add(new CanvasChangeSubscriptions.Key(HolderType.PLAYER,player.getStringUUID(),null));
            }else for(var ref:watch.references()){
                if(ref.role()==StudioDataInput.Role.TARGET)continue; // delivered potion lanes own those subscriptions
                HolderType type=switch(ref.source()){case ITEM->HolderType.ITEM;case PLAYER->HolderType.PLAYER;case WORLD->HolderType.WORLD;default->throw new IllegalArgumentException("Unsupported watch domain");};
                if(type==HolderType.PLAYER&&player==null)continue;
                keys.add(new CanvasChangeSubscriptions.Key(type,type==HolderType.ITEM?registration.identity:type==HolderType.PLAYER?player.getStringUUID():null,VariableId.parse(ref.key())));
            }
        }
        INSTANCES.put(stack,registration);INDEX.put(registration,keys);ExternalRuleService.refreshChangeListener();
    }
    private static void expire(Registration r,ItemStack stack,boolean fresh){
        var data=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY);
        if(data!=r.components){r.components=data;r.nextExpiry=TemporaryModifierData.read(stack).stream().mapToLong(TemporaryModifier::expiresAt).min().orElse(Long.MAX_VALUE);}
        var carrier=r.carrier.get();if(carrier==null||r.nextExpiry>carrier.level().getGameTime()||!located(r,stack,carrier))return;
        var holder=RealityMod.getInstance().getHolderBridge().ofItemStack(stack);
        if(holder instanceof NeoForgeItemStackVariableHolder item){
            if(fresh){try(var ignored=VariableChangeJournal.batch()){item.expireModifiers();}}
            else item.expireModifiers();
        }
        r.components=null;r.nextExpiry=Long.MAX_VALUE;
    }
    private static boolean located(Registration r,ItemStack stack,Entity carrier){
        if(stack==null||stack.isEmpty()||carrier==null||carrier.isRemoved()||!BlueprintStacks.eventIdentity(stack).equals(r.identity))return false;
        return carrying(stack,carrier);
    }
    static boolean carrying(ItemStack stack,Entity carrier){
        if(stack==null||stack.isEmpty()||carrier==null||carrier.isRemoved())return false;
        if(carrier instanceof ItemEntity item)return item.getItem()==stack;
        if(carrier instanceof ServerPlayer player){
            if(player.containerMenu.getCarried()==stack)return true;
            for(int i=0;i<player.getInventory().getContainerSize();i++)if(player.getInventory().getItem(i)==stack)return true;
        }else if(carrier instanceof LivingEntity living)for(var slot:EquipmentSlot.values())if(living.getItemBySlot(slot)==stack)return true;
        return false;
    }
    public static void prune(long now,boolean force){
        if(!force&&lastPrune!=Long.MIN_VALUE&&now-lastPrune<20)return;lastPrune=now;
        for(var r:INDEX.subscribers()){
            var stack=r.stack.get();var carrier=r.carrier.get();
            if(!located(r,stack,carrier)||BlueprintItem.definition(stack,carrier.level()).orElse(null)!=r.definition){INDEX.remove(r);if(stack!=null)INSTANCES.remove(stack);}
        }
        ExternalRuleService.refreshChangeListener();
    }
    public static void append(List<VariableChangeJournal.Change> batch,Map<CanvasChangeQueue.Key,CanvasChangeQueue.Task> tasks){
        for(var r:INDEX.matching(batch)){
            var stack=r.stack.get();var carrier=r.carrier.get();
            if(!located(r,stack,carrier)||BlueprintItem.definition(stack,carrier.level()).orElse(null)!=r.definition)continue;
            var player=r.player==null?null:carrier.level().getServer().getPlayerList().getPlayer(r.player);
            if(r.player!=null&&(player==null||player!=carrier))continue;
            var matched=new ArrayList<CanvasEventProgram>();var sources=new HashSet<UUID>();
            for(var program:r.programs){
                if(!program.acceptsTime(carrier.level().getDayTime()))continue;
                if(ExternalRuleService.changeSuppressed(key(r,program)))continue;
                var selected=program.changeSources(watch->batch.stream().anyMatch(c->(watch.all()||watch.references().stream().anyMatch(ref->ref.role()!=StudioDataInput.Role.TARGET&&ref.source().accepts(c.key().type())&&ref.key().equals(c.key().variable().toString())))
                        &&(c.key().type()==HolderType.WORLD||c.key().type()==HolderType.ITEM&&c.key().holder().equals(r.identity)
                        ||c.key().type()==HolderType.PLAYER&&r.player!=null&&c.key().holder().equals(r.player.toString()))));
                if(!selected.isEmpty()){matched.add(program);sources.addAll(selected);}
            }
            if(matched.isEmpty())continue;
            var input=new BlueprintContext(stack,carrier.level(),player,r.references).withPosition("self",carrier).withPosition("actor",player).withPosition("observer",player).withForm(r.form).withEventSources(sources);captures++;
            var accepted=List.copyOf(matched);
            for(var program:accepted){var key=key(r,program);tasks.putIfAbsent(key,new CanvasChangeQueue.Task(key,()->execute(r,program,accepted,input)));}
        }
    }
    private static boolean execute(Registration r,CanvasEventProgram program,List<CanvasEventProgram> accepted,BlueprintContext input){
        var stack=r.stack.get();var carrier=r.carrier.get();
        if(!located(r,stack,carrier)||BlueprintItem.definition(stack,carrier.level()).orElse(null)!=r.definition)return false;
        var player=r.player==null?null:carrier.level().getServer().getPlayerList().getPlayer(r.player);
        if(r.player!=null&&(player==null||player!=carrier))return false;
        var owner=r.definition.resolve(input,r.form).stateId();
        try{
            var eligible=new HashSet<UUID>();
            for(var candidate:accepted)if(candidate.owner().equals(owner)&&(candidate==program||!ExternalRuleService.changeVisited(key(r,candidate))))eligible.add(candidate.id());
            var mod=RealityMod.getInstance();var bridge=mod.getHolderBridge();var item=bridge.ofItemStack(stack);
            if(item==null||!item.holderId().equals(r.identity))return false;
            var event=com.reality.core.event.EventContext.builder(com.reality.core.event.EventType.VARIABLE_CHANGED,"reality:object-change")
                    .withExecutor(player==null?null:bridge.ofPlayer(player)).withHeldItem(item).withWorld(bridge.ofLevel(carrier.level()))
                    .withGameTime(carrier.level().getGameTime()).withDeduplicationKey(UUID.randomUUID().toString()).withAttribute("external_change_programs",eligible).build();
            var holders=new EnumMap<VariableDomain,VariableHolder>(VariableDomain.class);holders.put(VariableDomain.ITEM,item);holders.put(VariableDomain.WORLD,bridge.ofLevel(carrier.level()));if(player!=null)holders.put(VariableDomain.PLAYER,bridge.ofPlayer(player));
            var roles=CanvasEventSubjects.freeze(event,input,r.references);
            return BlueprintEventTransaction.execute(r.definition,owner,event,input,roles,CanvasEventSubjects.holders(event,holders),mod.getPlayerStateManager().getVariableRegistry()::find,p->eligible.contains(p.id())).contains(key(r,program));
        }catch(RuntimeException error){
            if(error.getSuppressed().length>0)throw error;
            long now=carrier.level().getGameTime();if(now-r.warning>=100){r.warning=now;RealityMod.LOGGER.warn("物品 {} 数值变化分支未执行：{}",r.definition.name(),error.getMessage());}return false;
        }
    }
    private BlueprintChangeRuntime(){}
}
