package com.reality.neoforge.item.blueprint;

import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasRegion;

import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import java.util.*;

/** Frozen numeric inputs; an absent original block is not replaced by a same-definition neighbor. */
final class BlueprintBlockContext implements StudioDataInput.Context {
    private final BlueprintContext actorData,targetData;
    private final boolean actorPresent,targetPresent,blockPresent;
    private final CanvasRegion.Position position;
    private final Map<VariableId,Double> own=new HashMap<>();
    private final Map<StudioDataInput,OptionalDouble> timing=new HashMap<>();
    BlueprintBlockContext(Level level,BlockPos pos,BlueprintBlockEntity block,ServerPlayer actor,ServerPlayer target,List<StudioDataInput> references){
        var plain=references.stream().map(ref->new StudioDataInput(ref.kind(),ref.source(),ref.key(),ref.constant(),ref.inputs())).toList();
        actorData=new BlueprintContext(ItemStack.EMPTY,level,actor,plain).withPosition("actor",actor);targetData=new BlueprintContext(ItemStack.EMPTY,level,target,plain).withPosition("actor",target);
        actorPresent=actor!=null;targetPresent=target!=null;blockPresent=block!=null;
        if(blockPresent)for(var ref:references)if(ref.source()==VariableDomain.BLOCK&&ref.kind()==StudioDataInput.Kind.VARIABLE){var id=VariableId.parse(ref.key());block.effectiveRaw(id).ifPresent(v->own.put(id,v));}
        if(block!=null)for(var ref:references)if(ref.kind()==StudioDataInput.Kind.TIMER)timing.put(ref,BlueprintBlockRuntime.timerValue(block,ref.subject(),VariableId.parse(ref.key()),actor,target));
        position=new CanvasRegion.Position(pos.getX()+.5,pos.getY()+.5,pos.getZ()+.5,level.dimension().location().toString());
    }
    public CanvasRegion.Position position(String s){return switch(s){case "self"->position;case "actor"->actorData.position("actor");case "target"->targetData.position("actor");default->null;};}
    public boolean available(VariableDomain d){return d==VariableDomain.BLOCK&&blockPresent||d==VariableDomain.WORLD||d==VariableDomain.PLAYER&&actorPresent;}
    public OptionalDouble variable(VariableDomain d,VariableId id){if(d!=VariableDomain.BLOCK)return actorData.variable(d,id);var value=own.get(id);return value==null?OptionalDouble.empty():OptionalDouble.of(value);}
    public OptionalDouble builtin(VariableDomain d,String key){return actorData.builtin(d,key);}
    public boolean available(StudioDataInput.Subject s){return s.role()==StudioDataInput.Role.TARGET?s.domain()==VariableDomain.PLAYER&&targetPresent:s.role()!=StudioDataInput.Role.OBSERVER&&available(s.domain());}
    public OptionalDouble variable(StudioDataInput.Subject s,VariableId id){return !available(s)?OptionalDouble.empty():s.role()==StudioDataInput.Role.TARGET?targetData.variable(s.domain(),id):variable(s.domain(),id);}
    public OptionalDouble builtin(StudioDataInput.Subject s,String key){return !available(s)?OptionalDouble.empty():s.role()==StudioDataInput.Role.TARGET?targetData.builtin(s.domain(),key):builtin(s.domain(),key);}
    public OptionalDouble timer(StudioDataInput.Subject s,VariableId id){return timing.getOrDefault(StudioDataInput.timer(s,id.toString()),OptionalDouble.empty());}
}
