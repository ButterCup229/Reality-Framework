package com.reality.neoforge.entity;

import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasRegion;

import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.item.blueprint.BlueprintContext;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import java.util.*;

/** A frozen event snapshot: self, actual player actor and selected player stay separate. */
final class BlueprintEntityEventContext implements StudioDataInput.Context{
    private final BlueprintContext actorData,targetData;
    private final boolean actorPresent,targetPresent;
    private final boolean selfPresent;
    private final CanvasRegion.Position self;
    private final Map<VariableId,Double> own=new HashMap<>();
    private final Map<StudioDataInput,OptionalDouble> timing=new HashMap<>();
    BlueprintEntityEventContext(LivingEntity entity,ServerPlayer actor,ServerPlayer target,List<StudioDataInput> references){
        this(entity.level(),entity,actor,target,references,positionOf(entity));
    }
    BlueprintEntityEventContext(net.minecraft.world.level.Level level,LivingEntity entity,ServerPlayer actor,ServerPlayer target,List<StudioDataInput> references,CanvasRegion.Position origin){
        var plain=references.stream().map(r->new StudioDataInput(r.kind(),r.source(),r.key(),r.constant(),r.inputs())).toList();
        actorData=new BlueprintContext(ItemStack.EMPTY,level,actor,plain).withPosition("actor",actor);
        targetData=new BlueprintContext(ItemStack.EMPTY,level,target,plain).withPosition("actor",target);
        actorPresent=actor!=null;targetPresent=target!=null;selfPresent=entity!=null;self=entity==null?origin:positionOf(entity);
        if(entity!=null)for(var ref:references)if(ref.kind()==StudioDataInput.Kind.TIMER)timing.put(ref,BlueprintEntityEvents.timerValue(entity,ref.subject(),VariableId.parse(ref.key()),actor,target));
        if(entity!=null){var holder=RealityMod.getInstance().getHolderBridge().ofEntity(entity);
            for(var ref:references)if(ref.source()==VariableDomain.ENTITY&&ref.kind()==StudioDataInput.Kind.VARIABLE){var id=VariableId.parse(ref.key());holder.effectiveRaw(id).ifPresent(v->own.put(id,v));}}
    }
    static CanvasRegion.Position positionOf(LivingEntity e){return e==null?null:new CanvasRegion.Position(e.getX(),e.getY(),e.getZ(),e.level().dimension().location().toString());}
    public CanvasRegion.Position position(String s){return switch(s){case "self"->self;case "actor"->actorData.position("actor");case "target"->targetData.position("actor");default->null;};}
    public boolean available(VariableDomain d){return d==VariableDomain.ENTITY&&selfPresent||d==VariableDomain.WORLD||d==VariableDomain.PLAYER&&actorPresent;}
    public boolean available(StudioDataInput.Subject s){return s.role()==StudioDataInput.Role.TARGET?s.domain()==VariableDomain.PLAYER&&targetPresent:s.role()!=StudioDataInput.Role.OBSERVER&&available(s.domain());}
    public OptionalDouble variable(VariableDomain d,VariableId id){if(d!=VariableDomain.ENTITY)return actorData.variable(d,id);var value=own.get(id);return value==null?OptionalDouble.empty():OptionalDouble.of(value);}
    public OptionalDouble variable(StudioDataInput.Subject s,VariableId id){return !available(s)?OptionalDouble.empty():s.role()==StudioDataInput.Role.TARGET?targetData.variable(s.domain(),id):variable(s.domain(),id);}
    public OptionalDouble builtin(VariableDomain d,String key){return actorData.builtin(d,key);}
    public OptionalDouble builtin(StudioDataInput.Subject s,String key){return !available(s)?OptionalDouble.empty():s.role()==StudioDataInput.Role.TARGET?targetData.builtin(s.domain(),key):builtin(s.domain(),key);}
    public OptionalDouble timer(StudioDataInput.Subject s,VariableId id){return timing.getOrDefault(StudioDataInput.timer(s,id.toString()),OptionalDouble.empty());}
}
