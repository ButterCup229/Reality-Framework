package com.reality.neoforge.item.blueprint;

import com.reality.common.creator.trigger.CanvasChangeQueue;
import com.reality.common.creator.trigger.CanvasChangeSubscriptions;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasObjectChangeWatch;

import com.reality.core.event.*;
import com.reality.core.holder.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.creator.rule.ExternalRuleService;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import java.lang.ref.WeakReference;
import java.util.*;

/** Subscriptions for live potion payloads, only for recipients previously delivered
 * to by this exact source. No vicinity lookup, synthetic hit or replacement item. */
public final class BlueprintPotionChanges {
    private static final CanvasChangeSubscriptions<Registration> INDEX=new CanvasChangeSubscriptions<>();
    private static final Map<Entity,Registration> LOADED=new WeakHashMap<>();
    private static final class Registration {
        final WeakReference<Entity> carrier;final WeakReference<ItemStack> stack;
        final ItemBlueprint definition;final UUID owner,actor;final String identity;
        final List<CanvasEventProgram> programs;final List<StudioDataInput> refs;
        CustomData data;Set<BlueprintCombinationRuntime.PotionTarget> targets=Set.of();long warning=Long.MIN_VALUE/2;
        Registration(Entity carrier,ItemStack stack,ItemBlueprint definition,UUID owner,UUID actor){
            this.carrier=new WeakReference<>(carrier);this.stack=new WeakReference<>(stack);this.definition=definition;this.owner=owner;this.actor=actor;identity=BlueprintStacks.eventIdentity(stack);
            programs=definition.events().stream().filter(p->p.owner().equals(owner)&&p.potionInputs()&&p.changeWatch()!=null).toList();refs=programs.stream().flatMap(p->p.references().stream()).distinct().toList();
        }
    }
    public static boolean active(){return !INDEX.isEmpty();}
    public static void clear(){INDEX.clear();LOADED.clear();}
    public static void remove(Entity carrier){var old=LOADED.remove(carrier);if(old!=null){INDEX.remove(old);ExternalRuleService.refreshChangeListener();}}
    static void observe(Entity carrier,ItemStack stack,ItemBlueprint definition,UUID owner,UUID actor){
        if(!ExternalRuleService.changeRuntimeAvailable())return;
        var r=LOADED.get(carrier);
        if(r==null||r.definition!=definition||r.stack.get()!=stack||!r.identity.equals(BlueprintStacks.eventIdentity(stack))||!r.owner.equals(owner)||!Objects.equals(r.actor,actor)){
            remove(carrier);r=new Registration(carrier,stack,definition,owner,actor);if(r.programs.isEmpty())return;
            if(LOADED.size()>=4096){prune();if(LOADED.size()>=4096)throw new IllegalStateException("同时活动的药剂变化来源超过安全容量");}LOADED.put(carrier,r);
        }
        var data=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY);if(r.data==data)return;
        r.data=data;r.targets=BlueprintCombinationRuntime.potionTargets(stack,definition,actor);
        var keys=new HashSet<CanvasChangeSubscriptions.Key>();
        if(!r.targets.isEmpty())for(var p:r.programs){var w=p.changeWatch();
            if(w.all()){
                keys.add(new CanvasChangeSubscriptions.Key(HolderType.ITEM,r.identity,null));keys.add(new CanvasChangeSubscriptions.Key(HolderType.WORLD,null,null));
                if(actor!=null)keys.add(new CanvasChangeSubscriptions.Key(HolderType.PLAYER,actor.toString(),null));
                for(var t:r.targets)keys.add(new CanvasChangeSubscriptions.Key(t.player()?HolderType.PLAYER:HolderType.ENTITY,t.id().toString(),null));
            }else for(var ref:w.references()){
                var id=VariableId.parse(ref.key());
                if(ref.role()==StudioDataInput.Role.TARGET){for(var t:r.targets){var type=t.player()?HolderType.PLAYER:HolderType.ENTITY;if(ref.source().accepts(type))keys.add(new CanvasChangeSubscriptions.Key(type,t.id().toString(),id));}}
                else if(ref.source()==VariableDomain.WORLD)keys.add(new CanvasChangeSubscriptions.Key(HolderType.WORLD,null,id));
                else if(ref.source()==VariableDomain.ITEM)keys.add(new CanvasChangeSubscriptions.Key(HolderType.ITEM,r.identity,id));
                else if(ref.source()==VariableDomain.PLAYER&&actor!=null)keys.add(new CanvasChangeSubscriptions.Key(HolderType.PLAYER,actor.toString(),id));
            }
        }
        INDEX.put(r,keys);ExternalRuleService.refreshChangeListener();
    }
    private static boolean valid(Registration r){var c=r.carrier.get();var s=r.stack.get();return c!=null&&s!=null&&!s.isEmpty()&&!c.isRemoved()&&r.identity.equals(BlueprintStacks.eventIdentity(s))&&BlueprintPotionRuntime.validPayload(c,s,r.definition,r.owner,r.actor);}
    public static void prune(){for(var r:INDEX.subscribers())if(!valid(r)){INDEX.remove(r);var c=r.carrier.get();if(c!=null)LOADED.remove(c);}LOADED.entrySet().removeIf(e->!valid(e.getValue()));}
    private static LivingEntity target(ServerLevel level,BlueprintCombinationRuntime.PotionTarget address){
        if(address.player())return level.getServer().getPlayerList().getPlayer(address.id());
        for(var dimension:level.getServer().getAllLevels())if(dimension.getEntity(address.id()) instanceof LivingEntity living&&!(living instanceof ServerPlayer))return living;return null;
    }
    private static CanvasChangeQueue.Key key(Registration r,CanvasEventProgram p,UUID target){return BlueprintEventTransaction.key(p,r.identity,r.actor,target);}
    private static boolean matches(Registration r,BlueprintCombinationRuntime.PotionTarget target,CanvasObjectChangeWatch watch,VariableChangeJournal.Change change){
        var k=change.key();boolean self=k.type()==HolderType.ITEM&&k.holder().equals(r.identity),world=k.type()==HolderType.WORLD,
                actor=k.type()==HolderType.PLAYER&&r.actor!=null&&k.holder().equals(r.actor.toString()),recipient=k.type()==(target.player()?HolderType.PLAYER:HolderType.ENTITY)&&k.holder().equals(target.id().toString());
        if(watch.all())return self||world||actor||recipient;
        return watch.references().stream().anyMatch(ref->ref.source().accepts(k.type())&&ref.key().equals(k.variable().toString())
                &&(ref.role()==StudioDataInput.Role.TARGET?recipient:self||world||actor));
    }
    public static void append(List<VariableChangeJournal.Change> changes,Map<CanvasChangeQueue.Key,CanvasChangeQueue.Task> tasks){
        for(var r:INDEX.matching(changes)){
            if(!valid(r))continue;var carrier=r.carrier.get();var stack=r.stack.get();var level=(ServerLevel)carrier.level();var bridge=RealityMod.getInstance().getHolderBridge();
            record Delivery(LivingEntity target,Set<UUID> programs,Set<UUID> sources){}
            var deliveries=new ArrayList<Delivery>();
            for(var address:r.targets.stream().sorted(Comparator.comparing(t->t.id().toString())).toList()){var target=target(level,address);if(target==null||!target.isAlive())continue;
                var programs=new HashSet<UUID>();var sources=new HashSet<UUID>();
                for(var p:r.programs)if(p.acceptsTime(level.getDayTime())&&!ExternalRuleService.changeSuppressed(key(r,p,address.id()))){var selected=p.changeSources(w->changes.stream().anyMatch(c->matches(r,address,w,c)));if(!selected.isEmpty()){sources.addAll(selected);programs.add(p.id());}}
                if(programs.isEmpty())continue;
                deliveries.add(new Delivery(target,Set.copyOf(programs),Set.copyOf(sources)));
            }
            var scheduled=new java.util.concurrent.atomic.AtomicBoolean();
            for(var delivery:deliveries)for(var p:r.programs)if(delivery.programs().contains(p.id())){
                var key=key(r,p,delivery.target().getUUID());tasks.putIfAbsent(key,new CanvasChangeQueue.Task(key,()->{
                    if(!valid(r)||!scheduled.compareAndSet(false,true))return false;
                    var trace=ExternalRuleService.captureChanges();
                    BlueprintPotionRuntime.afterDelivery(carrier,()->{
                        if(!valid(r))return java.util.concurrent.CompletableFuture.completedFuture(null);
                        try(var cause=ExternalRuleService.resumeChanges(trace)){
                            var calls=new ArrayList<java.util.function.Function<java.util.function.BooleanSupplier,java.util.concurrent.CompletableFuture<Void>>>();
                            for(var d:deliveries)calls.add(current->{
                                var target=d.target();if(!valid(r)||target.isRemoved()||!target.isAlive()||target.level()!=level||target instanceof ServerPlayer player&&level.getServer().getPlayerList().getPlayer(player.getUUID())!=player)return java.util.concurrent.CompletableFuture.completedFuture(null);
                                var actor=r.actor==null?null:level.getServer().getPlayerList().getPlayer(r.actor);
                                var programs=r.programs.stream().filter(candidate->d.programs().contains(candidate.id())&&!ExternalRuleService.changeSuppressed(trace,key(r,candidate,target.getUUID()))).map(CanvasEventProgram::id).collect(java.util.stream.Collectors.toUnmodifiableSet());
                                if(programs.isEmpty())return java.util.concurrent.CompletableFuture.completedFuture(null);
                                var input=new BlueprintContext(stack,level,actor,r.refs).withPosition("self",carrier).withPotionTarget(target,r.actor).withPotionSource(current).withEventSources(d.sources());
                                var event=EventContext.builder(EventType.VARIABLE_CHANGED,r.definition.eventKey()).withExecutor(actor==null?null:bridge.ofPlayer(actor))
                                    .withTarget(target instanceof ServerPlayer player?bridge.ofPlayer(player):bridge.ofEntity(target)).withHeldItem(bridge.ofItemStack(stack)).withWorld(bridge.ofLevel(level))
                                    .withGameTime(level.getGameTime()).withDeduplicationKey(UUID.randomUUID().toString()).withAttribute("studio_inputs",input).withAttribute("studio_item_state",r.owner.toString()).withAttribute("external_change_programs",programs).build();
                                return BlueprintEventTransaction.settledAction(()->com.reality.neoforge.creator.editor.CreatorWorkbenchService.event(event));
                            });
                            return BlueprintPotionRuntime.continueFlow(carrier,stack,r.definition,r.owner,r.actor,calls);
                        }
                    });
                    // Actual completion marks all affected keys after the atomic write.
                    return false;
                }));
            }
        }
    }
    private BlueprintPotionChanges(){}
}
