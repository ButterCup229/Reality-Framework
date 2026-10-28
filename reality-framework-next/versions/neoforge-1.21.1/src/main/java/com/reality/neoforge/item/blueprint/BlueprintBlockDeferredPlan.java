package com.reality.neoforge.item.blueprint;

import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.common.creator.trigger.CanvasDeferredStore;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.reality.core.variable.VariableDomain;
import com.reality.neoforge.RealityMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.*;
import net.minecraft.server.MinecraftServer;
import java.util.*;

/** Execution planning only; the shared world queue owns persistence and crash recovery. */
final class BlueprintBlockDeferredPlan {
    record Result(boolean retry,boolean cancel,List<CanvasEventProgram.Effect> effects,CanvasEffectEngine.Holders holders,boolean skipped,com.reality.neoforge.creator.script.ExternalJavaScriptRuntime.GraphOutput output){Result(boolean retry,boolean cancel,List<CanvasEventProgram.Effect> effects,CanvasEffectEngine.Holders holders,boolean skipped){this(retry,cancel,effects,holders,skipped,null);}}
    static Result evaluate(CanvasDeferredStore.Task task,CanvasEventProgram program,MinecraftServer server,long now){
        var source=task.blockSource();var actor=task.actor()==null?null:server.getPlayerList().getPlayer(task.actor());var target=source.target()==null?null:server.getPlayerList().getPlayer(source.target());
        var level=server.getLevel(ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(task.dimension())));var pos=BlockPos.of(source.position());
        if(task.sequenceWait()&&level!=null){
            var range=task.mounts(program).range();var inside=range.region().contains(new BlueprintBlockContext(level,pos,null,actor,target,List.of()));
            if(inside!=null&&inside!=task.expectedInside(range.mode()))return new Result(false,true,List.of(),null,false);
        }
        if(level==null||task.actor()!=null&&actor==null||source.target()!=null&&target==null||!task.destroyed()&&!level.hasChunkAt(pos))return new Result(true,false,List.of(),null,false);
        var block=!task.destroyed()&&level.getBlockEntity(pos) instanceof BlueprintBlockEntity b&&task.item().toString().equals(b.holderId())&&task.blueprint().equals(b.itemId())&&source.flow().equals(b.flowId())?b:null;
        var budgets=block==null?null:BlueprintBlockRuntime.loadedBudgets(block);
        if(block!=null&&com.reality.neoforge.creator.script.BlueprintObjectScripts.busy(block)&&now>=task.due())return new Result(true,false,List.of(),null,false);
        if(task.sequenceWait()&&block==null)return new Result(false,true,List.of(),null,false);
        boolean needsBudget=!task.sequenceWait()&&(program.references().stream().anyMatch(r->r.kind()==StudioDataInput.Kind.TIMER)||program.nodes().stream().anyMatch(n->n.effect()!=null&&n.effect().timingValue()));
        if(block!=null&&budgets==null&&needsBudget)return new Result(true,false,List.of(),null,false);
        var input=new BlueprintBlockContext(level,pos,block,actor,target,now>=task.due()&&!task.sequenceWait()?program.references():List.of());
        var mounts=task.mounts(program);var range=mounts.range();boolean cancel=range!=null&&range.enabled()&&mounts.timer().exit().equals("cancel");
        if(cancel){var inside=range.region().contains(input);if(inside==null)return new Result(true,false,List.of(),null,false);if(inside!=task.expectedInside(range.mode()))return new Result(false,true,List.of(),null,false);}
        if(now<task.due()||task.sequenceWait())return new Result(false,false,List.of(),null,false);
        var evaluation=program.evaluatePlanFromTrigger(input,task.priority());var effects=new ArrayList<>(evaluation.effects());boolean skipped=block==null&&(effects.removeIf(e->e.target()==VariableDomain.BLOCK||e.timingValue())||!evaluation.scripts().isEmpty());
        var bridge=RealityMod.getInstance().getHolderBridge();CanvasEffectEngine.Holders holders=s->switch(s.domain()){
            case BLOCK->block;case WORLD->bridge.ofLevel(level);case PLAYER->{var player=s.role()==StudioDataInput.Role.TARGET?target:s.role()==StudioDataInput.Role.OBSERVER?null:actor;yield player==null?null:bridge.ofPlayer(player);}default->null;
        };
        if(budgets!=null)holders=budgets.holders(holders,actor,target);
        var definition=block==null?null:block.definition().orElse(null);
        java.util.function.BooleanSupplier guard=()->com.reality.neoforge.creator.rule.ExternalRuleService.changeRuntimeAvailable()&&(actor==null||server.getPlayerList().getPlayer(actor.getUUID())==actor)&&(target==null||server.getPlayerList().getPlayer(target.getUUID())==target)
            &&(block==null?!(level.hasChunkAt(pos)&&level.getBlockEntity(pos) instanceof BlueprintBlockEntity live&&task.item().toString().equals(live.holderId())):!block.isRemoved()&&level.hasChunkAt(pos)&&level.getBlockEntity(pos)==block&&block.definition().orElse(null)==definition);
        var output=new com.reality.neoforge.creator.script.ExternalJavaScriptRuntime.GraphOutput(task.item(),UUID.nameUUIDFromBytes((task.actor()+":"+task.target()).getBytes(java.nio.charset.StandardCharsets.UTF_8)),VariableDomain.BLOCK,program,new CanvasEventProgram.Evaluation(effects,evaluation.scripts()),input,()->new BlueprintBlockContext(level,pos,block,actor,target,program.references()),holders,guard,block==null?Set.of(com.reality.common.script.javascript.JavaScriptRole.SELF):Set.of());
        return new Result(false,false,List.copyOf(effects),holders,skipped,output);
    }
    private BlueprintBlockDeferredPlan(){}
}
