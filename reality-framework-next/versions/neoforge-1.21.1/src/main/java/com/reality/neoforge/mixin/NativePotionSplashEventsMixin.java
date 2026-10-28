package com.reality.neoforge.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.*;
import com.reality.core.event.EventType;
import com.reality.neoforge.event.NativePotionEvents;
import net.minecraft.world.effect.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.projectile.ThrownPotion;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ThrownPotion.class)
public abstract class NativePotionSplashEventsMixin {
    @Unique private NativePotionEvents.Batch reality$splash;
    @WrapMethod(method="applySplash")
    private void reality$splashBatch(Iterable<MobEffectInstance> effects,Entity direct,Operation<Void> original){
        var previous=reality$splash;var batch=NativePotionEvents.begin((ThrownPotion)(Object)this,EventType.ON_POTION_HIT);reality$splash=batch;
        try{original.call(effects,direct);}finally{reality$splash=previous;}
        if(batch!=null)batch.flush();
    }
    @WrapOperation(method="applySplash",at=@At(value="INVOKE",target="Lnet/minecraft/world/entity/LivingEntity;addEffect(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)Z"))
    private boolean reality$acceptedStatus(LivingEntity target,MobEffectInstance effect,Entity source,Operation<Boolean> original){
        // A stronger/identical existing status can return false, but the potion still hit.
        boolean accepted=original.call(target,effect,source);if(reality$splash!=null)reality$splash.capture(target);return accepted;
    }
    @WrapOperation(method="applySplash",at=@At(value="INVOKE",target="Lnet/minecraft/world/effect/MobEffect;applyInstantenousEffect(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/LivingEntity;ID)V"))
    private void reality$instant(MobEffect effect,Entity source,Entity owner,LivingEntity target,int amplifier,double strength,Operation<Void> original){
        original.call(effect,source,owner,target,amplifier,strength);if(reality$splash!=null)reality$splash.capture(target);
    }
}
