package com.reality.neoforge.mixin;

import com.reality.neoforge.creator.player.PlayerContacts;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
public abstract class PlayerContactCollisionMixin {
    @Inject(method="push(Lnet/minecraft/world/entity/Entity;)V",at=@At("HEAD"),cancellable=true)
    private void reality$push(Entity other,CallbackInfo ci){if(!PlayerContacts.canCollide((Entity)(Object)this,other))ci.cancel();}
    @Inject(method="canCollideWith",at=@At("HEAD"),cancellable=true)
    private void reality$collision(Entity other,CallbackInfoReturnable<Boolean> cir){if(!PlayerContacts.canCollide((Entity)(Object)this,other))cir.setReturnValue(false);}
}
