package com.reality.neoforge.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.reality.core.event.EventType;
import com.reality.neoforge.event.NativePotionEvents;
import net.minecraft.world.effect.*;
import net.minecraft.world.entity.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(AreaEffectCloud.class)
public abstract class NativePotionCloudEventsMixin {
    @Unique private NativePotionEvents.Batch reality$cloud;
    @WrapMethod(method="tick")
    private void reality$cloudBatch(Operation<Void> original){
        var previous=reality$cloud;var batch=NativePotionEvents.begin((AreaEffectCloud)(Object)this,EventType.ON_POTION_PULSE);reality$cloud=batch;
        try{original.call();}finally{reality$cloud=previous;}
        if(batch!=null)batch.flush();
    }
    @WrapOperation(method="tick",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/LivingEntity;addEffect(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)Z"))
    private boolean reality$acceptedStatus(LivingEntity target,MobEffectInstance effect,Entity source,Operation<Boolean> original){
        boolean accepted=original.call(target,effect,source);if(reality$cloud!=null)reality$cloud.capture(target);return accepted;
    }
    @WrapOperation(method="tick",at=@At(value="INVOKE",target="Lnet/minecraft/world/effect/MobEffect;applyInstantenousEffect(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/LivingEntity;ID)V"))
    private void reality$instant(MobEffect effect,Entity source,Entity owner,LivingEntity target,int amplifier,double strength,Operation<Void> original){
        original.call(effect,source,owner,target,amplifier,strength);if(reality$cloud!=null)reality$cloud.capture(target);
    }
}
