package com.reality.neoforge.mixin;

import com.reality.neoforge.creator.player.PlayerContacts;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Minecarts implement their own push and do not call Entity.push. */
@Mixin(AbstractMinecart.class)
public abstract class PlayerContactMinecartMixin {
    @Inject(method="push(Lnet/minecraft/world/entity/Entity;)V",at=@At("HEAD"),cancellable=true)
    private void reality$minecart(Entity other,CallbackInfo ci){if(!PlayerContacts.canCollide((Entity)(Object)this,other))ci.cancel();}
}
