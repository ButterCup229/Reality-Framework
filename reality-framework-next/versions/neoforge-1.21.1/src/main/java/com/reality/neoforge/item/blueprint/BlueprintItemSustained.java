package com.reality.neoforge.item.blueprint;

import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.common.creator.script.CanvasScriptSustainedState;
import com.reality.common.creator.trigger.CanvasChangeQueue;
import com.reality.common.creator.trigger.CanvasSustainedState;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.content.ItemResolutionCache;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.script.CanvasPhysicalScripts;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.reality.core.holder.*;
import com.reality.core.variable.VariableDomain;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.creator.rule.ExternalRuleService;
import com.reality.neoforge.creator.script.ExternalJavaScriptRuntime;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.*;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Real carrier ticks renew state; render reads, containers and offline inventory never execute.
 * Instances hold only bounded transient evaluation caches. The sole persisted field is a halt
 * after an uncertain rollback, so restarting cannot silently re-enable that unsafe generation. */
public final class BlueprintItemSustained {
    private static final String HALTED="reality:canvas_sustain_halted";
    private static final CanvasEffectEngine ENGINE=new CanvasEffectEngine();
    private static final ItemResolutionCache SELECTIONS=new ItemResolutionCache(128,128);
    private static final Map<ItemStack,Registration> INSTANCES=new WeakHashMap<>();
    private static final class Registration {
        final ItemBlueprint definition;final ItemBlueprint.Form form;final WeakReference<Entity> carrier;final UUID player;
        final List<CanvasEventProgram> programs;final List<StudioDataInput> refs;
        final Map<UUID,CanvasSustainedState> states=new HashMap<>();final Map<UUID,String> signatures=new HashMap<>();final Set<UUID> halted=new HashSet<>();
        final Map<UUID,CanvasScriptSustainedState> scripts=new HashMap<>();boolean busy;
        long lastTick=Long.MIN_VALUE,warning=Long.MIN_VALUE/2;
        Registration(ItemStack stack,Entity carrier,ServerPlayer player,ItemBlueprint definition,ItemBlueprint.Form form,List<CanvasEventProgram> programs){
            this.definition=definition;this.form=form;this.carrier=new WeakReference<>(carrier);this.player=player==null?null:player.getUUID();this.programs=programs;
            var refs=new LinkedHashSet<>(definition.references(form));programs.forEach(p->refs.addAll(p.references()));this.refs=List.copyOf(refs);
            var data=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe();
            if(data.contains(HALTED)&&!data.contains(HALTED,Tag.TAG_COMPOUND))throw new IllegalArgumentException("物品持续状态停用记录损坏，原物品保留");
            var saved=data.getCompound(HALTED);if(saved.size()>4096)throw new IllegalArgumentException("物品持续配置历史超过容量");
            for(var p:programs){String signature=signature(p);signatures.put(p.id(),signature);
                if(saved.contains(p.id()+":"+signature))halted.add(p.id());
                if(CanvasPhysicalScripts.scripted(p))scripts.put(p.id(),new CanvasScriptSustainedState(p));else states.put(p.id(),new CanvasSustainedState(p));}
        }
    }
    public static void clear(){INSTANCES.clear();SELECTIONS.clear();}
    private static String signature(CanvasEventProgram p){
        try{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(com.reality.common.creator.schema.CreatorJson.JSON.toJson(p).getBytes(StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }
    static void tick(ItemStack stack,Entity carrier,ServerPlayer player,ItemBlueprint definition,ItemBlueprint.Form form,List<CanvasEventProgram> programs){
        if(programs.isEmpty()||!ExternalRuleService.changeRuntimeAvailable()||!BlueprintChangeRuntime.carrying(stack,carrier)||!BlueprintStacks.prepareRuntime(stack,definition,carrier.level(),player))return;
        try{sample(stack,carrier,player,definition,form,programs);}catch(RuntimeException error){ExternalRuleService.failChangeRuntime(error);}
    }
    private static void sample(ItemStack stack,Entity carrier,ServerPlayer player,ItemBlueprint definition,ItemBlueprint.Form form,List<CanvasEventProgram> programs){
        var r=INSTANCES.get(stack);
        if(r==null||r.definition!=definition||r.form!=form||r.carrier.get()!=carrier||!Objects.equals(r.player,player==null?null:player.getUUID())){
            if(INSTANCES.size()>=16_384){INSTANCES.entrySet().removeIf(e->!BlueprintChangeRuntime.carrying(e.getKey(),e.getValue().carrier.get()));if(INSTANCES.size()>=16_384)throw new IllegalStateException("活动物品持续流程超过容量");}
            r=new Registration(stack,carrier,player,definition,form,programs);INSTANCES.put(stack,r);
        }
        long now=carrier.level().getGameTime(),day=carrier.level().getDayTime();if(r.lastTick==now)return;r.lastTick=now;
        if(r.halted.size()==r.programs.size())return;
        // No value snapshot or graph traversal while all independent windows are closed.
        var current=r;
        if(r.programs.stream().noneMatch(p->!current.halted.contains(p.id())&&p.acceptsTime(day))){
            for(var p:r.programs)if(r.scripts.containsKey(p.id()))r.scripts.get(p.id()).observe(null,false,now,day);else r.states.get(p.id()).sample(null,false,now,day);return;
        }
        var input=new BlueprintContext(stack,carrier.level(),player,r.refs).withPosition("self",carrier).withForm(form);
        if(carrier instanceof LivingEntity living)for(var slot:EquipmentSlot.values())if(living.getItemBySlot(slot)==stack)input.withEquipmentSlot(slot.getName());
        var selected=SELECTIONS.resolve(definition,input,form).stateId();var effects=new ArrayList<CanvasEventProgram.Effect>();var sampled=new ArrayList<CanvasEventProgram>();
        if(!r.scripts.isEmpty()){scripted(stack,carrier,player,r,input,selected,now,day);return;}
        for(var p:r.programs){if(r.halted.contains(p.id()))continue;
            boolean hasPlayer=player!=null||p.references().stream().noneMatch(ref->ref.source()==VariableDomain.PLAYER)&&p.nodes().stream().noneMatch(n->n.effect()!=null&&n.effect().target()==VariableDomain.PLAYER);
            var outputs=r.states.get(p.id()).sample(input,hasPlayer&&p.owner().equals(selected),now,day);if(!outputs.isEmpty()){effects.addAll(outputs);sampled.add(p);}
        }
        if(effects.isEmpty())return;
        try{
            for(var e:effects)if(e.nativeStatus()!=null&&com.reality.neoforge.holder.NativeStatusEffects.validate(e.nativeStatus()).value().isInstantenous())throw new IllegalArgumentException("瞬时药水不作为物品持续状态续期");
            var mod=RealityMod.getInstance();var holders=new EnumMap<VariableDomain,VariableHolder>(VariableDomain.class);
            holders.put(VariableDomain.ITEM,mod.getHolderBridge().ofItemStack(stack));holders.put(VariableDomain.WORLD,mod.getHolderBridge().ofLevel(carrier.level()));
            if(player!=null)holders.put(VariableDomain.PLAYER,mod.getHolderBridge().ofPlayer(player));
            try(var batch=VariableChangeJournal.batch()){ENGINE.apply(ENGINE.planEffectsForSubjects(effects,com.reality.neoforge.creator.content.ContentApplicationEffects.holders(definition.id(),CanvasEffectEngine.legacy(holders)),mod.getPlayerStateManager().getVariableRegistry()::find));batch.commit();}
        }catch(RuntimeException error){
            if(error.getSuppressed().length>0){
                var registration=r;sampled.forEach(p->registration.halted.add(p.id()));
                try{CustomData.update(DataComponents.CUSTOM_DATA,stack,data->{var saved=data.getCompound(HALTED).copy();for(var p:sampled)saved.putBoolean(p.id()+":"+registration.signatures.get(p.id()),true);if(saved.size()>4096)throw new IllegalStateException("物品持续配置历史超过容量");data.put(HALTED,saved);});}catch(RuntimeException save){error.addSuppressed(save);}throw error;
            }
            for(var p:sampled)r.states.get(p.id()).retry(now);
            if(now-r.warning>=100){r.warning=now;RealityMod.LOGGER.warn("物品 {} 持续状态未续期：{}",definition.name(),error.getMessage());}
        }
    }
    private record Proposal(CanvasScriptSustainedState state,CanvasScriptSustainedState.Proposal value){}
    private static void scripted(ItemStack stack,Entity carrier,ServerPlayer player,Registration r,BlueprintContext input,UUID selected,long now,long day){
        var proposals=new LinkedHashMap<UUID,Proposal>();var outputs=new ArrayList<ExternalJavaScriptRuntime.GraphOutput>();boolean due=false;
        var mod=RealityMod.getInstance();var domains=new EnumMap<VariableDomain,VariableHolder>(VariableDomain.class);
        domains.put(VariableDomain.ITEM,mod.getHolderBridge().ofItemStack(stack));domains.put(VariableDomain.WORLD,mod.getHolderBridge().ofLevel(carrier.level()));if(player!=null)domains.put(VariableDomain.PLAYER,mod.getHolderBridge().ofPlayer(player));
        CanvasEffectEngine.Holders targets=com.reality.neoforge.creator.content.ContentApplicationEffects.holders(r.definition.id(),subject->subject.role()==StudioDataInput.Role.TARGET||subject.role()==StudioDataInput.Role.OBSERVER?null:domains.get(subject.domain()));
        var server=carrier.getServer();var trace=ExternalRuleService.captureChanges();
        java.util.function.BooleanSupplier current=()->INSTANCES.get(stack)==r&&ExternalRuleService.statusSourceActive(targets.statusSource())&&ExternalRuleService.changeRuntimeAvailable()&&input.currentSource(r.definition);
        try{
            for(var p:r.programs){if(r.halted.contains(p.id()))continue;
                boolean hasPlayer=player!=null||p.references().stream().noneMatch(ref->ref.source()==VariableDomain.PLAYER)&&p.nodes().stream().noneMatch(n->n.effect()!=null&&n.effect().target()==VariableDomain.PLAYER||n.script()!=null&&n.script().permissions().containsKey("actor"));
                boolean allowed=hasPlayer&&p.owner().equals(selected);var state=r.scripts.get(p.id());
                CanvasScriptSustainedState.Proposal proposal=null;
                CanvasEventProgram.Evaluation evaluation;
                if(state==null){
                    due|=!r.states.get(p.id()).sample(input,allowed,now,day).isEmpty();
                    evaluation=new CanvasEventProgram.Evaluation(r.states.get(p.id()).current(),List.of());
                }else{
                    if(r.busy){state.observe(input,allowed,now,day);continue;}
                    proposal=state.sample(input,allowed,now,day);due|=state.due(now);
                    if(proposal!=null)proposals.put(p.id(),new Proposal(state,proposal));
                    evaluation=proposal==null?new CanvasEventProgram.Evaluation(state.current(),List.of()):proposal.evaluation();
                }
                if(r.busy)continue;
                // Static siblings are part of the same settlement. Capture their own
                // dependencies too, rather than borrowing a live cache after code returns.
                var pending=proposal;
                var source=UUID.nameUUIDFromBytes(("item-sustain:"+r.definition.id()+":"+BlueprintStacks.eventIdentity(stack)).getBytes(StandardCharsets.UTF_8));
                outputs.add(new ExternalJavaScriptRuntime.GraphOutput(source,player==null?new UUID(0,0):player.getUUID(),VariableDomain.ITEM,p,evaluation,input,
                    ()->input.fresh(r.refs),targets,()->current.getAsBoolean()&&(pending==null||state.current(pending.token()))
                        &&Objects.equals(r.definition.resolve(input.fresh(r.refs),r.form).stateId(),selected)
                        &&p.acceptsTime(carrier.level().getDayTime())==p.acceptsTime(day)));
            }
            if(r.busy){r.states.values().forEach(s->s.retry(now));return;}
            if(proposals.isEmpty()){if(due)applyScriptStatuses(r,targets,Map.of(),now);return;}
            r.busy=true;
            var future=ExternalJavaScriptRuntime.executeGraph(outputs,current,resolved->{
                try(var cause=ExternalRuleService.resumeChanges(trace);var batch=VariableChangeJournal.batch()){
                    long tick=carrier.level().getGameTime();var replacements=new LinkedHashMap<UUID,List<CanvasEventProgram.Effect>>();int i=0;
                    for(var output:outputs){CanvasScriptSustainedState.validate(resolved.get(i));replacements.put(output.program().id(),resolved.get(i++));}
                    applyScriptStatuses(r,targets,replacements,tick);
                    for(var entry:proposals.entrySet()){var proposal=entry.getValue();proposal.state().resolve(proposal.value().token(),replacements.get(entry.getKey()),tick);}
                    r.scripts.values().forEach(s->s.renewed(tick));batch.commit();
                }
            });
            future.whenComplete((unused,error)->server.execute(()->{
                r.busy=false;if(error!=null)scriptFailure(stack,r,proposals,carrier.level().getGameTime(),new IllegalStateException(error));
            }));
        }catch(RuntimeException error){r.busy=false;scriptFailure(stack,r,proposals,now,error);}
    }
    private static void applyScriptStatuses(Registration r,CanvasEffectEngine.Holders targets,Map<UUID,List<CanvasEventProgram.Effect>> replacements,long now){
        var effects=new ArrayList<CanvasEventProgram.Effect>();
        for(var p:r.programs)if(!r.halted.contains(p.id())){
            if(replacements.containsKey(p.id()))effects.addAll(replacements.get(p.id()));
            else if(r.scripts.containsKey(p.id()))effects.addAll(r.scripts.get(p.id()).current());else effects.addAll(r.states.get(p.id()).current());
        }
        for(var e:effects)if(e.nativeStatus()!=null&&com.reality.neoforge.holder.NativeStatusEffects.validate(e.nativeStatus()).value().isInstantenous())throw new IllegalArgumentException("瞬时药水不作为物品持续状态续期");
        try(var batch=VariableChangeJournal.batch()){ENGINE.apply(ENGINE.planEffectsForSubjects(effects,targets,RealityMod.getInstance().getPlayerStateManager().getVariableRegistry()::find));batch.commit();}
        r.scripts.forEach((id,s)->{if(!replacements.containsKey(id))s.renewed(now);});
    }
    private static void scriptFailure(ItemStack stack,Registration r,Map<UUID,Proposal> proposals,long now,RuntimeException error){
        r.states.values().forEach(s->s.retry(now));r.scripts.values().forEach(s->s.retry(now));proposals.values().forEach(p->p.state().failed(p.value().token(),now));
        if(CanvasChangeQueue.uncertain(error)){
            r.halted.addAll(r.scripts.keySet());
            try{CustomData.update(DataComponents.CUSTOM_DATA,stack,data->{var saved=data.getCompound(HALTED).copy();for(var id:r.scripts.keySet())saved.putBoolean(id+":"+r.signatures.get(id),true);if(saved.size()>4096)throw new IllegalStateException("物品持续配置历史超过容量");data.put(HALTED,saved);});}catch(RuntimeException save){error.addSuppressed(save);}
            ExternalRuleService.failChangeRuntime(error);
        }
        if(now-r.warning>=100){r.warning=now;RealityMod.LOGGER.warn("物品 {} 持续代码未续期；已有状态自然结束：{}",r.definition.name(),error.getMessage());}
    }
    private BlueprintItemSustained(){}
}
