package com.reality.neoforge.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.reality.neoforge.holder.NativeEffectOrigins;
import com.reality.neoforge.holder.NativeEffectOriginCarrier;
import com.reality.neoforge.holder.NativeRuleStatuses;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Includes native attribute callbacks and NeoForge's add hooks in the same source scope. */
@Mixin(LivingEntity.class)
public abstract class NativeLivingEffectOriginMixin {
    @Inject(method="tickEffects",at=@At("HEAD"))
    private void reality$retainRuleStatuses(CallbackInfo ci){NativeRuleStatuses.tickBegin(reality$self());}
    @Inject(method="tickEffects",at=@At("RETURN"))
    private void reality$advanceRuleStatuses(CallbackInfo ci){NativeRuleStatuses.tickEnd(reality$self());com.reality.neoforge.holder.TimedNativeAttributes.tick(reality$self());}
    @Inject(method="onEffectRemoved",at=@At("RETURN"))
    private void reality$clearRuleStatus(MobEffectInstance effect,CallbackInfo ci){NativeRuleStatuses.removed(reality$self(),effect);}
    @Inject(method="forceAddEffect",at=@At("RETURN"))
    private void reality$replaceRuleStatus(MobEffectInstance effect,Entity source,CallbackInfo ci){NativeRuleStatuses.forced(reality$self(),effect);}
    @Unique private LivingEntity reality$self(){return (LivingEntity)(Object)this;}
    @Unique private static boolean reality$untracked(MobEffectInstance effect){return ((NativeEffectOriginCarrier)effect).reality$origin()==null;}
    @WrapMethod(method="addEffect(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)Z")
    private boolean reality$add(MobEffectInstance effect,Entity source,Operation<Boolean> original){
        NativeEffectOrigins.adding(reality$self(),effect);
        if(reality$untracked(effect))return original.call(effect,source);
        return NativeEffectOrigins.callback(reality$self(),effect,()->original.call(effect,source));
    }
    @WrapMethod(method="forceAddEffect")
    private void reality$force(MobEffectInstance effect,Entity source,Operation<Void> original){
        NativeEffectOrigins.adding(reality$self(),effect);
        if(reality$untracked(effect)){original.call(effect,source);return;}
        NativeEffectOrigins.callback(reality$self(),effect,()->{original.call(effect,source);});
    }
    @WrapMethod(method="onEffectAdded")
    private void reality$added(MobEffectInstance effect,Entity source,Operation<Void> original){if(reality$untracked(effect)){original.call(effect,source);return;}NativeEffectOrigins.callback(reality$self(),effect,()->{original.call(effect,source);});}
    @WrapMethod(method="onEffectUpdated")
    private void reality$updated(MobEffectInstance effect,boolean attributes,Entity source,Operation<Void> original){if(reality$untracked(effect)){original.call(effect,attributes,source);return;}NativeEffectOrigins.callback(reality$self(),effect,()->{original.call(effect,attributes,source);});}
    @WrapMethod(method="onEffectRemoved")
    private void reality$removed(MobEffectInstance effect,Operation<Void> original){if(reality$untracked(effect)){original.call(effect);return;}NativeEffectOrigins.callback(reality$self(),effect,()->{original.call(effect);});}
    @WrapOperation(method="tickEffects",at=@At(value="INVOKE",target="Lnet/neoforged/bus/api/IEventBus;post(Lnet/neoforged/bus/api/Event;)Lnet/neoforged/bus/api/Event;",remap=false))
    private net.neoforged.bus.api.Event reality$expired(net.neoforged.bus.api.IEventBus bus,net.neoforged.bus.api.Event event,Operation<net.neoforged.bus.api.Event> original){
        if(event instanceof net.neoforged.neoforge.event.entity.living.MobEffectEvent.Expired expired&&expired.getEffectInstance()!=null&&!reality$untracked(expired.getEffectInstance()))
            return NativeEffectOrigins.callback(reality$self(),expired.getEffectInstance(),()->original.call(bus,event));
        return original.call(bus,event);
    }
}
