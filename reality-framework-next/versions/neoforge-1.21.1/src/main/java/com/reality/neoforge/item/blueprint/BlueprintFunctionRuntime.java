package com.reality.neoforge.item.blueprint;

import com.reality.core.creator.content.DefinitionIdentity;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.content.ItemResolutionCache;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasEventSource;
import com.reality.core.creator.trigger.CanvasRegion;

import com.reality.core.event.*;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.creator.editor.CreatorWorkbenchService;
import com.reality.neoforge.creator.player.PlayerActions;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import java.util.*;

/** Item-local state travels with the stack; no inventory-slot or render-driven execution. */
public final class BlueprintFunctionRuntime {
    private static final String TIMERS="reality:canvas_timers", SPENT="reality:durability_spent";
    private record ConditionalItem(ItemBlueprint definition,ItemBlueprint.Form form,java.lang.ref.WeakReference<net.minecraft.world.entity.Entity> carrier,UUID player,com.reality.core.creator.trigger.CanvasConditionalClocks clocks){}
    private static final Map<ItemStack,ConditionalItem> CONDITIONAL=new WeakHashMap<>();
    private static ConditionalItem conditional(ItemStack stack,net.minecraft.world.entity.Entity carrier,ServerPlayer player,ItemBlueprint definition,ItemBlueprint.Form form,FormPlan plan){
        var r=CONDITIONAL.get(stack);UUID who=player==null?null:player.getUUID();
        if(r==null||r.definition()!=definition||r.form()!=form||r.carrier().get()!=carrier||!Objects.equals(r.player(),who)){
            r=new ConditionalItem(definition,form,new java.lang.ref.WeakReference<>(carrier),who,new com.reality.core.creator.trigger.CanvasConditionalClocks(plan.timers().stream().map(Timer::program).toList()));CONDITIONAL.put(stack,r);
        }return r;
    }
    private record Timer(CanvasEventProgram program,CanvasEventSource source,String key,String signature) {}
    private record FormPlan(List<Timer> timers,List<StudioDataInput> references,List<BlueprintRangeRuntime.Range> ranges,boolean changes,List<CanvasEventProgram> sustained) {}
    private record Plan(ItemBlueprint definition,Map<ItemBlueprint.Form,FormPlan> forms) {}
    private static final Map<DefinitionIdentity<ItemBlueprint>,Plan> PLANS=new LinkedHashMap<>(16,.75f,true);
    private static final ItemResolutionCache SELECTIONS=new ItemResolutionCache(128,128);
    private record Attack(long tick,UUID victim,ItemBlueprint.Durability durability) {}
    private static final Map<ItemStack,Attack> ATTACKS=new WeakHashMap<>();
    private static final Map<UUID,Long> WARNINGS=new HashMap<>();
    private static long timerSnapshots;
    private static Plan plan(ItemBlueprint item){
        var key=new DefinitionIdentity<>(item);var plan=PLANS.get(key);if(plan!=null)return plan;
        var forms=new EnumMap<ItemBlueprint.Form,FormPlan>(ItemBlueprint.Form.class);
        for(var form:ItemBlueprint.Form.values()){
            var events=item.events().stream().filter(e->item.automaticAllowed(e,form)).toList();
            var refs=new LinkedHashSet<>(item.references(form));events.forEach(e->refs.addAll(e.references()));
            // A combination may name an action as its first event and still own a clock.
            // Select clocks by schedule, not by the program's primary event field.
            forms.put(form,new FormPlan(events.stream().flatMap(e->e.eventSources().stream().filter(s->s.clock()!=null).map(s->new Timer(e,s,s.id().toString(),s.clock().toString()))).toList(),List.copyOf(refs),events.stream().flatMap(e->e.eventSources().stream().filter(s->s.range()!=null).map(s->new BlueprintRangeRuntime.Range(e,s))).toList(),events.stream().anyMatch(e->e.changeWatch()!=null),events.stream().filter(e->e.event()==EventType.CONDITION_SUSTAINED).toList()));
        }
        plan=new Plan(item,Map.copyOf(forms));
        PLANS.put(key,plan);if(PLANS.size()>128)PLANS.remove(PLANS.keySet().iterator().next());return plan;
    }
    public static void clear(){CONDITIONAL.clear();PLANS.clear();SELECTIONS.clear();ATTACKS.clear();WARNINGS.clear();BlueprintEventTransaction.clear();BlueprintCombinationRuntime.clear();BlueprintRangeRuntime.clear();BlueprintChangeRuntime.clear();BlueprintItemSustained.clear();timerSnapshots=0;}
    public static long timerSnapshots(){return timerSnapshots;}
    /** Only the physical item's own due-clock list can authorize an interval input. Actions in
     * the same combination remain real independent inputs; they do not need a due clock token. */
    public static boolean acceptsInput(CanvasEventProgram program,EventContext event){
        if(!program.accepts(event.eventType())||!program.acceptsActionTime(event.gameTime()))return false;
        if(!program.acceptsInput(event.eventType(),event.getAttribute("studio_inputs").orElse(null) instanceof StudioDataInput.Context input?input:null))return false;
        if(event.eventType()==EventType.VARIABLE_CHANGED)return event.getAttribute("external_change_programs").orElse(null) instanceof Set<?> selected&&selected.contains(program.id());
        if(CanvasEventProgram.spatialEvent(event.eventType()))return program.transition()!=null
                &&event.getAttribute("external_range_programs").orElse(null) instanceof Set<?> ranges&&ranges.contains(program.id());
        return event.eventType()!=EventType.INTERVAL||program.schedule()!=null
                &&event.getAttribute("external_due_programs").orElse(null) instanceof Set<?> due&&due.contains(program.id());
    }
    /** A time-of-day requirement filters a real clock pulse; entering its window does not
     * manufacture one or restart the physical item's elapsed clock. Check this before
     * capturing holders/resolving the appearance graph on an otherwise idle tick. */
    static boolean timerInputDue(CanvasEventProgram program,long elapsed,long worldDayTime,long count,Long last,Long lastDay){
        return program.timerInputDue(elapsed,worldDayTime,count,last,lastDay);
    }
    public static void event(Level level,ServerPlayer player,ItemStack stack,EventType type,String key){
        events(level,player,stack,List.of(type),key);
    }
    public static void events(Level level,ServerPlayer player,ItemStack stack,List<EventType> types,String key){
        events(level,player,stack,types,key,player);
    }
    public static void events(Level level,ServerPlayer player,ItemStack stack,List<EventType> types,String key,net.minecraft.world.entity.Entity carrier){
        events(level,player,stack,types,key,carrier,null);
    }
    /** A successful block click belongs to the permitted held object as well as the global rule.
     * The clicked position is available for immediate guards; it is not a fabricated holder. */
    public static void blockInteraction(Level level,ServerPlayer player,ItemStack stack,net.minecraft.core.BlockPos position,String key){
        // Opening a block may succeed even when the held item is forbidden. Keep the
        // genuine global interaction, but do not execute that item's local outputs.
        if(stack.isEmpty()||!PlayerActions.canUse(player,stack)){globalEvents(player,List.of(EventType.ON_INTERACT),key);return;}
        events(level,player,stack,List.of(EventType.ON_INTERACT),key,player,
                new com.reality.core.creator.trigger.CanvasRegion.Position(position.getX()+.5,position.getY()+.5,position.getZ()+.5,level.dimension().location().toString()));
    }
    private static void events(Level level,ServerPlayer player,ItemStack stack,List<EventType> types,String key,net.minecraft.world.entity.Entity carrier,com.reality.core.creator.trigger.CanvasRegion.Position clicked){
        if(level.isClientSide()||stack.isEmpty())return;
        var item=BlueprintItem.definition(stack,level).orElse(null);
        if(item==null||item.events().stream().noneMatch(e->e.acceptsActionTime(level.getGameTime())&&types.stream().anyMatch(e::accepts))
                ||!BlueprintStacks.prepareRuntime(stack,item,level,player)){
            globalEvents(player,types,key);return;
        }
        var input=new BlueprintContext(stack,level,player,plan(item).forms().get(ItemBlueprint.Form.HELD).references()).withPosition("self",carrier).withPosition("target",clicked);
        if(carrier instanceof net.minecraft.world.entity.LivingEntity living)for(var slot:net.minecraft.world.entity.EquipmentSlot.values())if(living.getItemBySlot(slot)==stack){
            input.withEquipmentSlot(slot.getName());
            if(types.contains(EventType.ON_EQUIPMENT_TICK)||types.contains(EventType.ON_BLOCK))input.withSourceGuard(()->{
                var equipment=BlueprintEquipmentRuntime.equipment(stack,living);
                return living.isAlive()&&living.getItemBySlot(slot)==stack&&equipment!=null&&equipment.activeIn(slot.getName());
            });
        }
        var owner=SELECTIONS.resolve(item,input).stateId();if(owner==null){globalEvents(player,types,key);return;}
        BlueprintEventTransaction.nativeAction(()->{for(var type:types)CreatorWorkbenchService.event(context(level,player,stack,item,input,owner,type,key).build());});
    }
    private static void globalEvents(ServerPlayer player,List<EventType> types,String key){
        for(var type:types)com.reality.neoforge.creator.rule.ExternalRuleService.nativePlayerEvent(type,player,key);
    }
    private static EventContext.Builder context(Level level,ServerPlayer player,ItemStack stack,ItemBlueprint item,BlueprintContext input,UUID owner,EventType type,String key){
        var bridge=RealityMod.getInstance().getHolderBridge();
        return EventContext.builder(type,item.eventKey()).withExecutor(player==null?null:bridge.ofPlayer(player)).withObserver(player==null?null:bridge.ofPlayer(player))
                .withWorld(bridge.ofLevel(level)).withHeldItem(bridge.ofItemStack(stack)).withGameTime(level.getGameTime())
                .withDeduplicationKey(key).withAttribute("studio_inputs",input).withAttribute("studio_item_state",owner.toString());
    }
    public static void tick(Level level,ServerPlayer player,ItemStack stack){
        tick(level,player,stack,player);
    }
    public static void tick(Level level,ServerPlayer player,ItemStack stack,net.minecraft.world.entity.Entity carrier){
        if(level.isClientSide()||stack.isEmpty())return;
        BlueprintDeferredRuntime.observe(stack,carrier);
        var definition=BlueprintItem.definition(stack,level).orElse(null);
        if(definition==null)return;var form=carrier instanceof net.minecraft.world.entity.item.ItemEntity?ItemBlueprint.Form.GROUND:ItemBlueprint.Form.HELD;
        if(!definition.budgets().isEmpty()){
            if(!BlueprintStacks.prepareRuntime(stack,definition,level,player))return;
            try{BlueprintItemTimeBudgets.observe(stack,level,definition);}
            catch(RuntimeException error){long now=level.getGameTime();if(now-WARNINGS.getOrDefault(definition.id(),Long.MIN_VALUE/2)>=100){WARNINGS.put(definition.id(),now);RealityMod.LOGGER.warn("Item time budget observation rejected; original data preserved: {}",error.getMessage());}return;}
        }
        var plan=plan(definition).forms().get(form);
        if(plan.changes())BlueprintChangeRuntime.observe(stack,carrier,player,definition,form);
        if(!plan.sustained().isEmpty())BlueprintItemSustained.tick(stack,carrier,player,definition,form,plan.sustained());
        if(plan.timers().isEmpty()&&plan.ranges().isEmpty())return;
        if(!BlueprintStacks.prepareRuntime(stack,definition,level,player))return;
        long now=level.getGameTime();var saved=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe().getCompound(TIMERS);
        Map<String,CompoundTag> changes=null;Set<UUID> due=null;var dueSources=new HashSet<UUID>();BlueprintContext input=null;UUID selected=null;
        if(!plan.ranges().isEmpty()&&BlueprintRangeRuntime.needsSample(stack,definition,now)){
            input=new BlueprintContext(stack,level,player,plan.references()).withPosition("self",carrier).withForm(form);selected=SELECTIONS.resolve(definition,input,form).stateId();
            for(var entry:BlueprintRangeRuntime.poll(stack,definition,plan.ranges(),selected,carrier,input,now).entrySet()){
                String identity=RealityMod.getInstance().getHolderBridge().ofItemStack(stack).holderId();
                input.withEventSources(entry.getValue().sources());CreatorWorkbenchService.event(context(level,player,stack,definition,input,selected,entry.getKey(),"external-range:"+identity+":"+now)
                        .withAttribute("external_range_programs",entry.getValue().programs()).build());
            }
        }
        var conditional=conditional(stack,carrier,player,definition,form,plan);boolean sampleConditions=conditional.clocks().begin(now);
        for(var timer:plan.timers()){
            var program=timer.program();
            if(conditional.clocks().contains(program.id())){
                if(!sampleConditions)continue;
                if(input==null){input=new BlueprintContext(stack,level,player,plan.references()).withPosition("self",carrier).withForm(form);timerSnapshots++;selected=SELECTIONS.resolve(definition,input,form).stateId();}
                if(conditional.clocks().sample(program.id(),player==null?null:player.getUUID(),null,selected,input)&&program.acceptsTime(level.getDayTime())){if(due==null)due=new HashSet<>();due.add(program.id());dueSources.add(timer.source().id());}
                continue;
            }
            String key=timer.key();var row=saved.getCompound(key);String signature=timer.signature();
            boolean fresh=!signature.equals(row.getString("configuration"))||!row.contains("start")||now<row.getLong("start");
            long start=fresh?now:row.getLong("start"),elapsed=now-start,count=fresh?0:row.getLong("count");Long last=fresh||!row.contains("last")?null:row.getLong("last");
            Long lastDay=fresh||!row.contains("day")?null:row.getLong("day");boolean fire=program.clockInputDue(timer.source(),elapsed,level.getDayTime(),count,last,lastDay);
            // All clocks start on first observation of the physical item. Inactive forms do not
            // consume repetitions. Do not snapshot holders or walk the graph on non-due ticks.
            if(fire){if(input==null){input=new BlueprintContext(stack,level,player,plan.references()).withPosition("self",carrier).withForm(form);timerSnapshots++;selected=SELECTIONS.resolve(definition,input,form).stateId();}fire=program.owner().equals(selected);}
            // Keep the due observation even when ALL already collected INTERVAL, or a delayed
            // output is waiting. Otherwise an action completing in this same tick could reuse
            // that clock pulse when the inventory is sampled again. Combination progress itself
            // avoids a second component write when that pulse carries no new information.
            if(fresh||fire){var next=new CompoundTag();next.putString("configuration",signature);next.putLong("start",start);next.putLong("count",fire?count+1:count);if(fire)next.putLong("last",elapsed);else if(last!=null)next.putLong("last",last);if(fire&&timer.source().clock().timerMode().equals("daily"))next.putLong("day",Math.floorDiv(level.getDayTime(),24000));else if(lastDay!=null)next.putLong("day",lastDay);if(changes==null)changes=new HashMap<>();changes.put(key,next);}
            if(fire&&program.acceptsTime(level.getDayTime())){if(due==null)due=new HashSet<>();due.add(program.id());dueSources.add(timer.source().id());}
        }
        if(sampleConditions)conditional.clocks().finish();
        if(changes!=null){var updates=changes;CustomData.update(DataComponents.CUSTOM_DATA,stack,data->{var timers=data.getCompound(TIMERS);updates.forEach(timers::put);data.put(TIMERS,timers);});}
        if(due!=null){
            input.withEventSources(dueSources);
            var holder=RealityMod.getInstance().getHolderBridge().ofItemStack(stack);String identity=holder==null?definition.id().toString():holder.holderId();
            CreatorWorkbenchService.event(context(level,player,stack,definition,input,selected,EventType.INTERVAL,"external-tick:"+identity+":"+now).withAttribute("external_due_programs",Set.copyOf(due)).build());
        }
    }
    public static double spent(ItemStack stack){return stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe().getDouble(SPENT);}
    public static void captureAttack(ItemStack stack,Level level,net.minecraft.world.entity.Entity victim,ItemBlueprint.Durability durability){
        ATTACKS.put(stack,new Attack(level.getGameTime(),victim.getUUID(),durability));
    }
    public static void attackDurability(ItemStack stack,Level level,net.minecraft.world.entity.player.Player player,net.minecraft.world.entity.Entity victim){
        var captured=ATTACKS.remove(stack);
        if(captured!=null&&captured.tick()==level.getGameTime()&&captured.victim().equals(victim.getUUID()))applyDurability(stack,level,player,captured.durability(),true);
        else durability(stack,level,player,true);
    }
    public static void durability(ItemStack stack,Level level,net.minecraft.world.entity.player.Player player,boolean attack){
        if(level.isClientSide()||player.getAbilities().instabuild)return;
        var d=BlueprintItem.definition(stack,level).map(item->item.resolve(new BlueprintContext(stack,level,player,item.references())).capabilities().durability()).orElse(null);
        applyDurability(stack,level,player,d,attack);
    }
    private static void applyDurability(ItemStack stack,Level level,net.minecraft.world.entity.player.Player player,ItemBlueprint.Durability d,boolean attack){
        spendDurability(stack,level,player,d,d==null?0:attack?d.attackCost():d.breakCost());
    }
    public static void spendDurability(ItemStack stack,Level level,net.minecraft.world.entity.player.Player player,ItemBlueprint.Durability d,double cost){
        if(d==null||level.isClientSide()||stack.isEmpty()||player.getAbilities().instabuild||stack.getCount()!=1)return;
        double amount=spent(stack)+cost;
        // Invalid arithmetic must not tear down the server damage/tick pipeline or destroy the item.
        if(!Double.isFinite(amount)){
            var id=BlueprintItem.id(stack).orElse(null);long now=level.getGameTime();
            if(now-WARNINGS.getOrDefault(id,Long.MIN_VALUE/2)>=100){if(WARNINGS.size()>128)WARNINGS.clear();WARNINGS.put(id,now);RealityMod.LOGGER.warn("Blueprint {} durability arithmetic overflow; item preserved, cost rejected",id);}return;
        }
        if(amount>=d.durability()){BlueprintDeferredRuntime.destroyed(stack);stack.shrink(1);player.level().playSound(null,player.blockPosition(),net.minecraft.sounds.SoundEvents.ITEM_BREAK,net.minecraft.sounds.SoundSource.PLAYERS,1,1);}
        else if(Double.compare(amount,spent(stack))!=0)CustomData.update(DataComponents.CUSTOM_DATA,stack,data->data.putDouble(SPENT,amount));
    }
}
