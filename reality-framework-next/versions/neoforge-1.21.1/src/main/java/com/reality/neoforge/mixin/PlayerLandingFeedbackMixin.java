package com.reality.neoforge.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.reality.neoforge.creator.player.PlayerFeedbackOrigin;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LivingEntity.class)
abstract class PlayerLandingFeedbackMixin {
    @WrapOperation(method="checkFallDamage",at=@At(value="INVOKE",target="Lnet/minecraft/server/level/ServerLevel;sendParticles(Lnet/minecraft/core/particles/ParticleOptions;DDDIDDDD)I"))
    private int reality$ownedDust(ServerLevel level,ParticleOptions particles,double x,double y,double z,int count,double dx,double dy,double dz,double speed,Operation<Integer> nativeCall){
        if((Object)this instanceof ServerPlayer source)return PlayerFeedbackOrigin.emit(source,()->nativeCall.call(level,particles,x,y,z,count,dx,dy,dz,speed));
        return nativeCall.call(level,particles,x,y,z,count,dx,dy,dz,speed);
    }
}
