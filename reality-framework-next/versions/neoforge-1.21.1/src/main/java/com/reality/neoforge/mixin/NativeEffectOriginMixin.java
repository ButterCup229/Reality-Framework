package com.reality.neoforge.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.reality.common.script.javascript.JavaScriptOrigin;
import com.reality.neoforge.holder.*;
import net.minecraft.core.Holder;
import net.minecraft.nbt.*;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.*;
import net.minecraft.world.entity.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

/** Metadata only: vanilla still owns duration, potency, hidden effects and actual gameplay. */
@Mixin(MobEffectInstance.class)
public abstract class NativeEffectOriginMixin implements NativeEffectOriginCarrier {
    @Shadow private MobEffectInstance hiddenEffect;
    @Unique private JavaScriptOrigin reality$nativeOrigin;
    @Unique private boolean reality$nativeOriginRestore;
    @Override public JavaScriptOrigin reality$origin(){return reality$nativeOrigin;}
    @Override public void reality$origin(JavaScriptOrigin origin){reality$nativeOrigin=origin;}
    @Override public boolean reality$originNeedsRestore(){return reality$nativeOriginRestore;}
    @Override public void reality$originNeedsRestore(boolean value){reality$nativeOriginRestore=value;}
    @Override public MobEffectInstance reality$hiddenEffect(){return hiddenEffect;}
    @Unique private MobEffectInstance reality$self(){return (MobEffectInstance)(Object)this;}

    @Inject(method="<init>(Lnet/minecraft/core/Holder;IIZZZLnet/minecraft/world/effect/MobEffectInstance;)V",at=@At("RETURN"))
    private void reality$constructed(Holder<MobEffect> type,int duration,int amplifier,boolean ambient,boolean visible,boolean icon,MobEffectInstance hidden,CallbackInfo ci){NativeEffectOrigins.constructed(reality$self());}
    @Inject(method="setDetailsFrom",at=@At("RETURN"))
    private void reality$details(MobEffectInstance source,CallbackInfo ci){NativeEffectOrigins.copy(reality$self(),source);}
    @WrapMethod(method="update")
    private boolean reality$updated(MobEffectInstance incoming,Operation<Boolean> original){
        var self=reality$self();
        boolean replace=incoming.getAmplifier()>self.getAmplifier()||incoming.getAmplifier()==self.getAmplifier()&&!self.isInfiniteDuration()&&(incoming.isInfiniteDuration()||incoming.getDuration()>self.getDuration());
        boolean changed=original.call(incoming);
        // Copy after vanilla snapshots the old active instance into the hidden chain.
        // Particle/icon-only updates do not change the owner of subsequent damage ticks.
        if(replace)NativeEffectOrigins.copy(self,incoming);return changed;
    }
    @Inject(method="save",at=@At("RETURN"))
    private void reality$saved(CallbackInfoReturnable<Tag> result){if(result.getReturnValue() instanceof CompoundTag tag)NativeEffectOrigins.save(reality$self(),tag);}
    @Inject(method="load",at=@At("RETURN"))
    private static void reality$loaded(CompoundTag tag,CallbackInfoReturnable<MobEffectInstance> result){if(result.getReturnValue()!=null)NativeEffectOrigins.load(result.getReturnValue(),tag);}

    @WrapMethod(method="tick")
    private boolean reality$tick(LivingEntity entity,Runnable updated,Operation<Boolean> original){
        if(reality$nativeOrigin==null)return original.call(entity,updated);
        return NativeEffectOrigins.callback(entity,reality$self(),()->original.call(entity,updated));
    }
    @WrapMethod(method="onEffectStarted")
    private void reality$started(LivingEntity entity,Operation<Void> original){if(reality$nativeOrigin==null){original.call(entity);return;}NativeEffectOrigins.callback(entity,reality$self(),()->{original.call(entity);});}
    @WrapMethod(method="onEffectAdded")
    private void reality$added(LivingEntity entity,Operation<Void> original){if(reality$nativeOrigin==null){original.call(entity);return;}NativeEffectOrigins.callback(entity,reality$self(),()->{original.call(entity);});}
    @WrapMethod(method="onMobHurt")
    private void reality$hurt(LivingEntity entity,DamageSource source,float amount,Operation<Void> original){if(reality$nativeOrigin==null){original.call(entity,source,amount);return;}NativeEffectOrigins.callback(entity,reality$self(),()->{original.call(entity,source,amount);});}
    @WrapMethod(method="onMobRemoved")
    private void reality$removed(LivingEntity entity,Entity.RemovalReason reason,Operation<Void> original){if(reality$nativeOrigin==null){original.call(entity,reason);return;}NativeEffectOrigins.callback(entity,reality$self(),()->{original.call(entity,reason);});}
}
