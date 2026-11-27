package com.reality.neoforge.mixin.client;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.reality.neoforge.client.render.player.ClientPlayerViewRenderer;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LivingEntity.class)
abstract class PlayerLivingFeedbackMixin {
    @WrapWithCondition(method={"baseTick","tickEffects","spawnItemParticles"},at=@At(value="INVOKE",target="Lnet/minecraft/world/level/Level;addParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)V"))
    private boolean reality$visibleParticles(Level level,ParticleOptions particle,double x,double y,double z,double dx,double dy,double dz){
        return !level.isClientSide||!((Object)this instanceof Player player)||!ClientPlayerViewRenderer.hiddenFeedback(player);
    }
}
