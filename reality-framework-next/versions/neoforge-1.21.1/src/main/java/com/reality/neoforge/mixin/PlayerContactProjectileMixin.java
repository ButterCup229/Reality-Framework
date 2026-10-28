package com.reality.neoforge.mixin;

import com.reality.neoforge.creator.player.PlayerContacts;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Projectile.class)
public abstract class PlayerContactProjectileMixin {
    @Inject(method="canHitEntity",at=@At("HEAD"),cancellable=true)
    private void reality$skipPlayer(Entity target,CallbackInfoReturnable<Boolean> cir){
        if(!PlayerContacts.canAttack((Projectile)(Object)this,target))cir.setReturnValue(false);
    }
}
