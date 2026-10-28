package com.reality.neoforge.entity;

import com.reality.core.holder.TemporaryModifier;
import com.reality.core.rule.context.ConditionEvaluationContext;
import com.reality.core.rule.model.VariableReference;
import com.reality.core.variable.VariableDomain;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.holder.TemporaryModifierData;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import java.util.*;

/** Server-thread visual reads only: never register holders, bind defaults or promote stored data. */
public final class PeekReadContext implements ConditionEvaluationContext {
    private final LivingEntity target;
    private final ServerPlayer observer;
    private final Map<VariableReference,Optional<Double>> values=new HashMap<>();
    public PeekReadContext(LivingEntity target,ServerPlayer observer){
        this.target=Objects.requireNonNull(target);this.observer=Objects.requireNonNull(observer);
        if(target.level()!=observer.level()||target.level().isClientSide())throw new IllegalArgumentException("Peek subjects must share a server level");
    }
    @Override public UUID observerId(){return observer.getUUID();}
    @Override public long gameTime(){return target.level().getGameTime();}
    @Override public int lightLevel(){return target.level().getMaxLocalRawBrightness(target.blockPosition());}
    @Override public Optional<Object> getAttribute(String key){return Optional.empty();}
    @Override public Optional<Double> getVariableValue(VariableReference ref){return values.computeIfAbsent(ref,this::read);}
    private Optional<Double> read(VariableReference ref){
        var mod=RealityMod.getInstance();if(mod==null)return Optional.empty();
        var id=ref.variableId();var raw=OptionalDouble.empty();
        switch(ref.targetType()){
            case PLAYER_SELF,OBSERVER -> {
                var manager=mod.getPlayerStateManager();
                if(manager==null||manager.getPlayerStateService()==null)return Optional.empty();
                var definition=manager.getVariableRegistry().find(id);
                if(definition.isEmpty()||!definition.get().domain().accepts(com.reality.core.holder.HolderType.PLAYER))return Optional.empty();
                var state=manager.getPlayerStateService().get(observer.getUUID());
                if(state.isPresent())raw=state.get().effectiveRaw(id);
                // Preserve legacy default semantics without state.get(), which promotes unknown values.
                if(raw.isEmpty()&&definition.get().domain()==VariableDomain.LEGACY)raw=OptionalDouble.of(definition.get().defaultValue());
            }
            case TARGET,HOLDER -> {
                var data=target.getPersistentData();var bag=data.getCompound("reality:variables");
                if(bag.contains(id.toString(),Tag.TAG_ANY_NUMERIC))raw=OptionalDouble.of(TemporaryModifier.value(TemporaryModifierData.read(data),id,bag.getDouble(id.toString()),gameTime()));
            }
            case WORLD,GLOBAL -> {
                var bridge=mod.getHolderBridge();if(bridge!=null)raw=bridge.getHolderService().getWorldHolder().effectiveRaw(id);
            }
            default -> { }
        }
        return raw.isPresent()&&Double.isFinite(raw.getAsDouble())?Optional.of(raw.getAsDouble()):Optional.empty();
    }
}
