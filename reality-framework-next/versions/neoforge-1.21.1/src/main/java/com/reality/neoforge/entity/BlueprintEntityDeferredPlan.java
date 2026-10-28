package com.reality.neoforge.entity;

import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.common.creator.trigger.CanvasDeferredStore;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.reality.core.variable.VariableDomain;
import com.reality.neoforge.RealityMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.LivingEntity;
import java.util.*;

/** Exact native UUID lookup only. An unloaded body is unknown, never presumed destroyed. */
public final class BlueprintEntityDeferredPlan {
    public record Result(boolean retry,boolean cancel,List<CanvasEventProgram.Effect> effects,CanvasEffectEngine.Holders holders,boolean skipped,com.reality.neoforge.creator.script.ExternalJavaScriptRuntime.GraphOutput output){public Result(boolean retry,boolean cancel,List<CanvasEventProgram.Effect> effects,CanvasEffectEngine.Holders holders,boolean skipped){this(retry,cancel,effects,holders,skipped,null);}}
    public static Result evaluate(CanvasDeferredStore.Task task,CanvasEventProgram program,MinecraftServer server,long now){
        var actor=task.actor()==null?null:server.getPlayerList().getPlayer(task.actor());var target=task.target()==null?null:server.getPlayerList().getPlayer(task.target());
        var level=server.getLevel(ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(task.dimension())));
        if(task.sequenceWait()&&level!=null){
            var range=task.mounts(program).range();boolean usesSelf=range.region().subject().equals("self")||range.region().shape().equals("sphere")&&range.region().origin().equals("self");
            if(!usesSelf){var inside=range.region().contains(new BlueprintEntityEventContext(level,null,actor,target,List.of(),null));if(inside!=null&&inside!=task.expectedInside(range.mode()))return new Result(false,true,List.of(),null,false);}
        }
        if(level==null||task.actor()!=null&&actor==null||task.target()!=null&&target==null)return new Result(true,false,List.of(),null,false);
        LivingEntity entity=null;
        if(!task.destroyed()){
            for(var dimension:server.getAllLevels())if(dimension.getEntity(task.item()) instanceof LivingEntity found){entity=found;break;}
            if(entity==null)return new Result(true,false,List.of(),null,false);
            var definition=BlueprintEntityRuntime.definition(entity);if(definition==null||!definition.id().equals(task.blueprint()))throw new IllegalStateException("原实体的模板已改变，保留等待记录，不修改新模板对象");
        }
        var body=entity!=null&&entity.isAlive()?entity:null;
        if(task.sequenceWait()&&body==null)return new Result(false,true,List.of(),null,false);
        var budgets=body==null?null:BlueprintEntityEvents.loadedBudgets(body);
        if(body!=null&&com.reality.neoforge.creator.script.BlueprintObjectScripts.busy(body)&&now>=task.due())return new Result(true,false,List.of(),null,false);
        boolean needsBudget=!task.sequenceWait()&&(program.references().stream().anyMatch(r->r.kind()==StudioDataInput.Kind.TIMER)||program.nodes().stream().anyMatch(n->n.effect()!=null&&n.effect().timingValue()));
        if(body!=null&&budgets==null&&needsBudget)return new Result(true,false,List.of(),null,false);
        var input=new BlueprintEntityEventContext(level,body,actor,target,now>=task.due()&&!task.sequenceWait()?program.references():List.of(),entity==null?task.origin():BlueprintEntityEventContext.positionOf(entity));
        var mounts=task.mounts(program);var range=mounts.range();boolean cancel=range!=null&&range.enabled()&&mounts.timer().exit().equals("cancel");
        if(cancel){var inside=range.region().contains(input);if(inside==null)return new Result(true,false,List.of(),null,false);if(inside!=task.expectedInside(range.mode()))return new Result(false,true,List.of(),null,false);}
        if(now<task.due()||task.sequenceWait())return new Result(false,false,List.of(),null,false);
        var evaluation=program.evaluatePlanFromTrigger(input,task.priority());var effects=new ArrayList<>(evaluation.effects());boolean skipped=body==null&&(effects.removeIf(e->e.target()==VariableDomain.ENTITY||e.timingValue())||!evaluation.scripts().isEmpty());
        var bridge=RealityMod.getInstance().getHolderBridge();CanvasEffectEngine.Holders holders=s->switch(s.domain()){
            case ENTITY->body==null?null:bridge.ofEntity(body);case WORLD->bridge.ofLevel(level);case PLAYER->{var p=s.role()==StudioDataInput.Role.TARGET?target:s.role()==StudioDataInput.Role.OBSERVER?null:actor;yield p==null?null:bridge.ofPlayer(p);}default->null;
        };
        if(budgets!=null)holders=budgets.holders(holders,actor,target);
        var definition=body==null?null:BlueprintEntityRuntime.definition(body);var origin=entity==null?task.origin():BlueprintEntityEventContext.positionOf(entity);var bodyLevel=body==null?null:body.level();
        java.util.function.BooleanSupplier guard=()->com.reality.neoforge.creator.rule.ExternalRuleService.changeRuntimeAvailable()&&(actor==null||server.getPlayerList().getPlayer(actor.getUUID())==actor)&&(target==null||server.getPlayerList().getPlayer(target.getUUID())==target)
            &&(body==null?task.destroyed():body.isAlive()&&!body.isRemoved()&&body.level()==bodyLevel&&BlueprintEntityRuntime.definition(body)==definition);
        var output=new com.reality.neoforge.creator.script.ExternalJavaScriptRuntime.GraphOutput(task.item(),UUID.nameUUIDFromBytes((task.actor()+":"+task.target()).getBytes(java.nio.charset.StandardCharsets.UTF_8)),VariableDomain.ENTITY,program,new CanvasEventProgram.Evaluation(effects,evaluation.scripts()),input,()->new BlueprintEntityEventContext(level,body,actor,target,program.references(),body==null?origin:BlueprintEntityEventContext.positionOf(body)),holders,guard,body==null?Set.of(com.reality.common.script.javascript.JavaScriptRole.SELF):Set.of());
        return new Result(false,false,List.copyOf(effects),holders,skipped,output);
    }
    private BlueprintEntityDeferredPlan(){}
}
