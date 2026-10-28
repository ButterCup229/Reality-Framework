package com.reality.neoforge.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.reality.neoforge.holder.NativeEffectOrigins;
import com.reality.neoforge.holder.NativeEffectOriginCarrier;
import net.minecraft.core.Holder;
import net.minecraft.world.effect.*;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.common.EffectCure;
import net.neoforged.neoforge.event.EventHooks;
import org.spongepowered.asm.mixin.Mixin;

/** NeoForge removal/cure events happen before LivingEntity's onEffectRemoved callback. */
@Mixin(value=EventHooks.class,remap=false)
public abstract class NativeEffectEventOriginMixin {
    @WrapMethod(method="onEffectRemoved(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/core/Holder;Lnet/neoforged/neoforge/common/EffectCure;)Z")
    private static boolean reality$removeType(LivingEntity entity,Holder<MobEffect> type,EffectCure cure,Operation<Boolean> original){
        var effect=entity.getEffect(type);return effect==null||((NativeEffectOriginCarrier)effect).reality$origin()==null?original.call(entity,type,cure):NativeEffectOrigins.callback(entity,effect,()->original.call(entity,type,cure));
    }
    @WrapMethod(method="onEffectRemoved(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/effect/MobEffectInstance;Lnet/neoforged/neoforge/common/EffectCure;)Z")
    private static boolean reality$removeInstance(LivingEntity entity,MobEffectInstance effect,EffectCure cure,Operation<Boolean> original){
        return effect==null||((NativeEffectOriginCarrier)effect).reality$origin()==null?original.call(entity,effect,cure):NativeEffectOrigins.callback(entity,effect,()->original.call(entity,effect,cure));
    }
}
