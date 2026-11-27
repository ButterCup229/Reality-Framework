package com.reality.neoforge.item.blueprint;

import com.reality.core.creator.content.DefinitionIdentity;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.reality.core.event.*;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import java.util.*;

/** Only an actual delivered hit opens a target lane. Clocks/ranges may continue that lane,
 * never manufacture a hit for a new visitor. Native potion pulses still rescan the real area. */
final class BlueprintPotionFlowRuntime {
    private static final String CLOCKS="reality:canvas_timers";
    private record Plan(List<CanvasEventProgram> programs,List<StudioDataInput> refs,List<BlueprintRangeRuntime.Range> ranges){}
    private static final Map<DefinitionIdentity<ItemBlueprint>,Map<UUID,Plan>> PLANS=new LinkedHashMap<>(16,.75f,true);
    private record Conditional(ItemBlueprint definition,UUID owner,UUID actor,java.lang.ref.WeakReference<Entity> carrier,com.reality.core.creator.trigger.CanvasConditionalClocks clocks){}
    private static final Map<ItemStack,Conditional> CONDITIONAL=new WeakHashMap<>();
    static void clear(){PLANS.clear();CONDITIONAL.clear();}
    private static Plan plan(ItemBlueprint definition,UUID owner){
        var key=new DefinitionIdentity<>(definition);var byOwner=PLANS.get(key);
        if(byOwner==null){byOwner=new HashMap<>();PLANS.put(key,byOwner);if(PLANS.size()>128)PLANS.remove(PLANS.keySet().iterator().next());}
        return byOwner.computeIfAbsent(owner,ignored->{var programs=definition.events().stream().filter(p->p.owner().equals(owner)&&p.potionInputs()).toList();return new Plan(programs,programs.stream().flatMap(p->p.references().stream()).distinct().toList(),programs.stream().flatMap(p->p.eventSources().stream().filter(s->s.range()!=null).map(s->new BlueprintRangeRuntime.Range(p,s))).toList());});
    }
    static void tick(ServerLevel level,Entity carrier,ItemStack stack,ItemBlueprint definition,UUID owner,UUID actorId){
        var plan=plan(definition,owner);if(plan.ranges().isEmpty()&&plan.programs().stream().noneMatch(p->p.schedule()!=null))return;
        long now=level.getGameTime();var saved=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe().getCompound(CLOCKS);
        var lane=CONDITIONAL.get(stack);
        if(lane==null||lane.definition()!=definition||!lane.owner().equals(owner)||!Objects.equals(lane.actor(),actorId)||lane.carrier().get()!=carrier){lane=new Conditional(definition,owner,actorId,new java.lang.ref.WeakReference<>(carrier),new com.reality.core.creator.trigger.CanvasConditionalClocks(plan.programs()));CONDITIONAL.put(stack,lane);}
        var conditional=lane.clocks();boolean sampleConditional=conditional.begin(now);
        var changes=new HashMap<String,CompoundTag>();var due=new HashSet<UUID>();var sources=new HashSet<UUID>();var sampled=new HashMap<UUID,Boolean>();
        for(var p:plan.programs())for(var source:p.eventSources())if(source.clock()!=null&&!conditional.contains(p.id())){
            Boolean fire=sampled.get(source.id());if(fire==null){
                String key=source.id().toString(),signature=source.clock().toString();var row=saved.getCompound(key);
                boolean fresh=!signature.equals(row.getString("configuration"))||!row.contains("start")||now<row.getLong("start");
                long start=fresh?now:row.getLong("start"),elapsed=now-start,count=fresh?0:row.getLong("count");Long last=fresh||!row.contains("last")?null:row.getLong("last"),lastDay=fresh||!row.contains("day")?null:row.getLong("day");
                // Source clock observation is shared; input windows are checked per program.
                fire=source.clock().due(elapsed,level.getDayTime(),count,last,lastDay);sampled.put(source.id(),fire);
                if(fresh||fire){var next=new CompoundTag();next.putString("configuration",signature);next.putLong("start",start);next.putLong("count",fire?count+1:count);if(fire)next.putLong("last",elapsed);else if(last!=null)next.putLong("last",last);if(fire&&source.clock().timerMode().equals("daily"))next.putLong("day",Math.floorDiv(level.getDayTime(),24000));else if(lastDay!=null)next.putLong("day",lastDay);changes.put(key,next);}
            }
            if(fire&&p.acceptsTime(level.getDayTime())){due.add(p.id());sources.add(source.id());}
        }
        if(!changes.isEmpty())CustomData.update(DataComponents.CUSTOM_DATA,stack,data->{var clocks=data.getCompound(CLOCKS);changes.forEach(clocks::put);data.put(CLOCKS,clocks);});
        if(due.isEmpty()&&plan.ranges().isEmpty()&&!conditional.active())return;
        var actor=actorId==null?null:level.getServer().getPlayerList().getPlayer(actorId);
        var targets=BlueprintCombinationRuntime.potionTargets(stack,definition,actorId).stream().sorted(Comparator.comparing(t->t.id().toString())).toList();
        var calls=new ArrayList<java.util.function.Function<java.util.function.BooleanSupplier,java.util.concurrent.CompletableFuture<Void>>>();
        for(var address:targets){var target=find(level,address);if(target==null||!target.isAlive())continue;
            var input=new BlueprintContext(stack,level,actor,plan.refs()).withPosition("self",carrier).withPotionTarget(target,actorId);
            for(var entry:BlueprintRangeRuntime.poll(stack,definition,plan.ranges(),owner,carrier,input,now).entrySet()){
                calls.add(current->continueInput(level,carrier,stack,definition,owner,actorId,target,plan.refs(),entry.getValue().sources(),entry.getKey(),entry.getValue().programs(),"range:"+now,current));
            }
            var targetDue=new HashSet<>(due);var targetSources=new HashSet<>(sources);
            if(sampleConditional&&conditional.active()){
                // BlueprintContext alone deliberately cannot read TARGET variables. Use the
                // same explicit event-role snapshot as execution, without dispatching an event.
                var bridge=RealityMod.getInstance().getHolderBridge();
                var roles=com.reality.common.creator.trigger.CanvasEventSubjects.freeze(EventContext.builder(EventType.INTERVAL,definition.eventKey())
                        .withExecutor(actor==null?null:bridge.ofPlayer(actor)).withTarget(target instanceof ServerPlayer player?bridge.ofPlayer(player):bridge.ofEntity(target)).build(),input,plan.refs());
                for(var p:plan.programs())if(conditional.contains(p.id())&&conditional.sample(p.id(),actorId,target.getUUID(),owner,roles)&&p.acceptsTime(level.getDayTime())){targetDue.add(p.id());targetSources.add(p.clockIdentity());}
            }
            if(!targetDue.isEmpty())calls.add(current->continueInput(level,carrier,stack,definition,owner,actorId,target,plan.refs(),targetSources,EventType.INTERVAL,targetDue,"clock:"+now,current));
        }
        if(sampleConditional)conditional.finish();
        BlueprintPotionRuntime.continueFlow(carrier,stack,definition,owner,actorId,calls);
    }
    private static java.util.concurrent.CompletableFuture<Void> continueInput(ServerLevel level,Entity carrier,ItemStack stack,ItemBlueprint definition,UUID owner,UUID actorId,LivingEntity target,List<StudioDataInput> refs,Set<UUID> sources,EventType event,Set<UUID> programs,String token,java.util.function.BooleanSupplier current){
        if(target.isRemoved()||!target.isAlive()||target.level()!=level||target instanceof ServerPlayer p&&level.getServer().getPlayerList().getPlayer(p.getUUID())!=p)return java.util.concurrent.CompletableFuture.completedFuture(null);
        var actor=actorId==null?null:level.getServer().getPlayerList().getPlayer(actorId);
        var input=new BlueprintContext(stack,level,actor,refs).withPosition("self",carrier).withPotionTarget(target,actorId).withPotionSource(current).withEventSources(sources);
        return BlueprintEventTransaction.settledAction(()->dispatch(level,stack,definition,owner,actor,target,input,event,programs,token));
    }
    private static LivingEntity find(ServerLevel level,BlueprintCombinationRuntime.PotionTarget target){
        if(target.player())return level.getServer().getPlayerList().getPlayer(target.id());
        for(var dimension:level.getServer().getAllLevels())if(dimension.getEntity(target.id()) instanceof LivingEntity living&&!(living instanceof ServerPlayer))return living;
        return null;
    }
    private static void dispatch(ServerLevel level,ItemStack stack,ItemBlueprint definition,UUID owner,ServerPlayer actor,LivingEntity target,BlueprintContext input,EventType event,Set<UUID> programs,String token){
        var bridge=RealityMod.getInstance().getHolderBridge();var holder=bridge.ofItemStack(stack);
        CreatorWorkbenchService.event(EventContext.builder(event,definition.eventKey()).withExecutor(actor==null?null:bridge.ofPlayer(actor)).withTarget(target instanceof ServerPlayer player?bridge.ofPlayer(player):bridge.ofEntity(target)).withHeldItem(holder).withWorld(bridge.ofLevel(level))
                .withGameTime(level.getGameTime()).withDeduplicationKey("potion-flow:"+holder.holderId()+":"+target.getUUID()+":"+token).withAttribute("studio_inputs",input).withAttribute("studio_item_state",owner.toString())
                .withAttribute(event==EventType.INTERVAL?"external_due_programs":"external_range_programs",Set.copyOf(programs)).build());
    }
    private BlueprintPotionFlowRuntime(){}
}
